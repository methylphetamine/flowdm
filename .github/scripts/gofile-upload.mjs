#!/usr/bin/env node
/**
 * Uploads a build artifact anonymously to Gofile and writes the share links to
 * the GitHub Actions job summary (and step outputs for the release notes).
 *
 * Flow (same as the FlowDM Android uploader):
 *   1. GET  https://gofile.io/js/wt.obf.js          -> website-token generator
 *   2. POST https://api.gofile.io/accounts          -> fresh guest account
 *   3. POST https://api.gofile.io/contents/createFolder -> fresh public folder
 *   4. POST https://upload.gofile.io/uploadfile     -> multipart file upload
 *
 * No secrets or tokens are printed; only the resulting public share links.
 */

import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import crypto from 'node:crypto';

const API_BASE = 'https://api.gofile.io';
const UPLOAD_URL = 'https://upload.gofile.io/uploadfile';
const WT_URL = 'https://gofile.io/js/wt.obf.js';
const USER_AGENT =
  'Mozilla/5.0 (Linux; Android 16; Pixel 9) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36';
const LANGUAGE = 'en-US';
const FALLBACK_SALT = '12af056dacea0b';
const SLOT_SECONDS = 14_400;
const MAX_ATTEMPTS = 3;

const filePath = process.env.GOFILE_FILE || 'FlowDM-1.0.0.apk';
const displayName = process.env.GOFILE_FILE_NAME || path.basename(filePath);
const uploadTimeoutMs = Number(process.env.GOFILE_UPLOAD_TIMEOUT_MS || 240_000);
const summaryPath = process.env.GITHUB_STEP_SUMMARY || '';
const outputPath = process.env.GITHUB_OUTPUT || '';
const runNumber = process.env.GITHUB_RUN_NUMBER || '';
const runId = process.env.GITHUB_RUN_ID || '';
const repo = process.env.GITHUB_REPOSITORY || '';
const serverUrl = process.env.GITHUB_SERVER_URL || 'https://github.com';
const runUrl = repo && runId ? `${serverUrl}/${repo}/actions/runs/${runId}` : '';
const commit = process.env.GITHUB_SHA || '';

let wtScript = '';
let wtScriptTried = false;
let fileSize = 0;

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

function formatBytes(bytes) {
  if (!Number.isFinite(bytes) || bytes < 0) return 'unknown';
  if (bytes < 1024) return `${bytes} B`;
  const units = ['KB', 'MB', 'GB', 'TB'];
  let value = bytes / 1024;
  let index = 0;
  while (value >= 1024 && index < units.length - 1) {
    value /= 1024;
    index += 1;
  }
  return `${value.toFixed(value >= 100 ? 0 : 1)} ${units[index]}`;
}

function markdownCell(value) {
  return String(value ?? '')
    .replace(/\r?\n/g, ' ')
    .replace(/\|/g, '\\|')
    .slice(0, 500);
}

function fallbackWt(accountToken) {
  const slot = Math.floor(Date.now() / 1000 / SLOT_SECONDS);
  const raw = `${USER_AGENT}::${LANGUAGE}::${accountToken}::${slot}::${FALLBACK_SALT}`;
  return crypto.createHash('sha256').update(raw).digest('hex');
}

async function fetchWithTimeout(url, options = {}, timeoutMs = 30_000) {
  return fetch(url, { ...options, signal: AbortSignal.timeout(timeoutMs) });
}

async function loadWtScript(force = false) {
  if (wtScriptTried && !force) return wtScript;
  wtScriptTried = true;
  if (force) wtScript = '';
  try {
    const response = await fetchWithTimeout(
      WT_URL,
      {
        headers: {
          'User-Agent': USER_AGENT,
          Accept: '*/*',
          Referer: 'https://gofile.io/',
        },
      },
      20_000
    );
    if (response.ok) {
      const text = await response.text();
      if (text.includes('generateWT')) wtScript = text;
    }
  } catch {
    // Fall back to the deterministic token formula below.
  }
  return wtScript;
}

function generateWt(script, accountToken) {
  if (script) {
    try {
      const sandbox = {
        navigator: { userAgent: USER_AGENT, language: LANGUAGE, languages: [LANGUAGE] },
        location: {
          href: 'https://gofile.io/',
          hostname: 'gofile.io',
          host: 'gofile.io',
          origin: 'https://gofile.io',
          protocol: 'https:',
          pathname: '/',
        },
        console,
      };
      sandbox.window = sandbox;
      sandbox.self = sandbox;
      sandbox.globalThis = sandbox;
      const context = vm.createContext(sandbox);
      vm.runInContext(script, context, { filename: 'wt.obf.js' });
      const factory = vm.runInContext('typeof generateWT === "function" ? generateWT : null', context);
      if (factory) {
        const result = String(factory(accountToken));
        if (/^[0-9a-f]{64}$/.test(result)) return result;
      }
    } catch {
      // Fall through to fallback.
    }
  }
  return fallbackWt(accountToken);
}

async function websiteToken(accountToken, forceRefresh = false) {
  return generateWt(await loadWtScript(forceRefresh), accountToken);
}

async function apiHeaders(token = '', withJson = false, forceRefreshWt = false) {
  const headers = {
    'User-Agent': USER_AGENT,
    'X-BL': LANGUAGE,
    'X-Website-Token': await websiteToken(token, forceRefreshWt),
    Origin: 'https://gofile.io',
    Referer: 'https://gofile.io/',
    Accept: 'application/json',
  };
  if (token) {
    headers.Authorization = `Bearer ${token}`;
    headers.Cookie = `accountToken=${token}`;
  }
  if (withJson) headers['Content-Type'] = 'application/json; charset=utf-8';
  return headers;
}

async function readJson(response) {
  const text = await response.text();
  try {
    return JSON.parse(text);
  } catch {
    return null;
  }
}

function describeError(response, json, fallback) {
  const status = json?.status ? ` ${json.status}` : '';
  const detail = typeof json?.data === 'string' && json.data ? `: ${json.data.slice(0, 160)}` : '';
  return `${fallback} (HTTP ${response?.status ?? '?'}${status}${detail})`;
}

function isTransientStatus(httpStatus, apiStatus) {
  const status = String(apiStatus || '').toLowerCase();
  return (
    httpStatus === 0 ||
    httpStatus === 408 ||
    httpStatus === 429 ||
    httpStatus >= 500 ||
    status === 'error-ratelimit' ||
    status === 'error-noresponse' ||
    status === ''
  );
}

function isAuthStatus(httpStatus, apiStatus) {
  const status = String(apiStatus || '').toLowerCase();
  return (
    httpStatus === 401 ||
    httpStatus === 403 ||
    ['error-token', 'error-wrongtoken', 'error-accountid', 'error-notpremium', 'error-notowner'].includes(status)
  );
}

class FatalUploadError extends Error {}

async function createGuestAccount() {
  let lastError = 'Gofile account request failed';
  for (let attempt = 1; attempt <= 4; attempt += 1) {
    const forceWt = attempt > 1;
    try {
      const response = await fetchWithTimeout(
        `${API_BASE}/accounts`,
        { method: 'POST', headers: await apiHeaders('', false, forceWt) },
        25_000
      );
      const json = await readJson(response);
      if (response.ok && json?.status === 'ok' && json.data?.token && json.data?.rootFolder) {
        return { token: json.data.token, rootFolder: json.data.rootFolder };
      }
      const apiStatus = json?.status || '';
      lastError = describeError(response, json, 'Could not create guest account');
      if (!isTransientStatus(response.status, apiStatus) && !isAuthStatus(response.status, apiStatus)) {
        throw new FatalUploadError(lastError);
      }
      if (isAuthStatus(response.status, apiStatus)) await loadWtScript(true);
    } catch (error) {
      if (error instanceof FatalUploadError) throw error;
      lastError = `Could not create guest account: ${error?.message || error}`;
    }
    if (attempt < 4) await sleep(1500 * attempt);
  }
  throw new Error(lastError);
}

async function createPublicFolder(token, rootFolder) {
  let lastError = 'Gofile folder request failed';
  for (let attempt = 1; attempt <= 4; attempt += 1) {
    try {
      const response = await fetchWithTimeout(
        `${API_BASE}/contents/createFolder`,
        {
          method: 'POST',
          headers: await apiHeaders(token, true, attempt > 1),
          body: JSON.stringify({
            parentFolderId: rootFolder,
            folderName: runNumber ? `FlowDM Build #${runNumber}` : undefined,
            public: true,
          }),
        },
        30_000
      );
      const json = await readJson(response);
      if (response.ok && json?.status === 'ok' && json.data?.id && json.data?.code && json.data?.type === 'folder') {
        return { id: json.data.id, code: json.data.code, name: json.data.name || '' };
      }
      const apiStatus = json?.status || '';
      lastError = describeError(response, json, 'Could not create public folder');
      if (isAuthStatus(response.status, apiStatus)) {
        await loadWtScript(true);
        throw new Error(lastError);
      } else if (!isTransientStatus(response.status, apiStatus)) {
        throw new FatalUploadError(lastError);
      }
    } catch (error) {
      if (error instanceof FatalUploadError) throw error;
      lastError = error?.message || String(error);
    }
    if (attempt < 4) await sleep(1500 * attempt);
  }
  throw new Error(lastError);
}

async function uploadOnce(token, folderId) {
  const form = new FormData();
  form.append('token', token);
  form.append('folderId', folderId);
  try {
    const stat = fs.statSync(filePath);
    if (stat.mtimeMs > 0) form.append('modTime', String(Math.floor(stat.mtimeMs / 1000)));
  } catch {
    // Ignore stat errors; readFileSync below reports missing files.
  }
  const bytes = fs.readFileSync(filePath);
  fileSize = bytes.length;
  const blob = new Blob([bytes], { type: 'application/vnd.android.package-archive' });
  form.append('file', blob, displayName);

  const headers = {
    'User-Agent': USER_AGENT,
    'X-BL': LANGUAGE,
    Accept: 'application/json',
    Origin: 'https://gofile.io',
    Referer: 'https://gofile.io/',
    Authorization: `Bearer ${token}`,
    Cookie: `accountToken=${token}`,
  };

  const response = await fetchWithTimeout(UPLOAD_URL, { method: 'POST', headers, body: form }, uploadTimeoutMs);
  const json = await readJson(response);
  if (response.ok && json?.status === 'ok' && json.data?.code) {
    return {
      code: String(json.data.code),
      id: json.data.id || '',
      parentFolderCode: json.data.parentFolderCode || '',
      size: Number(json.data.size) || fileSize,
      name: json.data.name || displayName,
    };
  }
  const error = new Error(describeError(response, json, 'Gofile upload failed'));
  error.httpStatus = response.status;
  error.apiStatus = json?.status || '';
  throw error;
}

async function uploadWithRetries(token, folderId) {
  let lastError;
  for (let attempt = 1; attempt <= 3; attempt += 1) {
    try {
      return await uploadOnce(token, folderId);
    } catch (error) {
      lastError = error;
      const httpStatus = error.httpStatus || 0;
      const apiStatus = error.apiStatus || '';
      console.error(`[gofile] upload attempt ${attempt}/3 failed: ${error.message}`);
      if (error instanceof FatalUploadError) throw error;
      if (!isTransientStatus(httpStatus, apiStatus) && !isAuthStatus(httpStatus, apiStatus)) {
        throw error;
      }
      if (isAuthStatus(httpStatus, apiStatus)) {
        // Ask the outer loop for a fresh guest account and folder.
        throw new Error(`Session rejected during upload: ${error.message}`);
      }
      if (attempt < 3) await sleep(3000 * attempt);
    }
  }
  throw lastError || new Error('Gofile upload failed');
}

async function runUpload() {
  if (!fs.existsSync(filePath)) throw new Error(`Upload file not found: ${filePath}`);
  fileSize = fs.statSync(filePath).size;

  let lastError;
  for (let attempt = 1; attempt <= MAX_ATTEMPTS; attempt += 1) {
    console.log(`[gofile] attempt ${attempt}/${MAX_ATTEMPTS}: preparing anonymous upload of ${displayName} (${formatBytes(fileSize)})`);
    try {
      const auth = await createGuestAccount();
      console.log('[gofile] guest session ready; creating a public folder');
      const folder = await createPublicFolder(auth.token, auth.rootFolder);
      console.log(`[gofile] public folder created (${folder.code}); uploading file`);
      const uploaded = await uploadWithRetries(auth.token, folder.id);
      const fileLink = `https://gofile.io/d/${uploaded.code}`;
      const folderLink = `https://gofile.io/d/${folder.code}`;
      console.log(`[gofile] upload complete: ${fileLink}`);
      return {
        fileLink,
        folderLink,
        fileCode: uploaded.code,
        folderCode: folder.code,
        folderName: folder.name,
        uploadedName: uploaded.name,
        size: uploaded.size,
      };
    } catch (error) {
      lastError = error;
      console.error(`[gofile] attempt ${attempt} failed: ${error?.message || error}`);
      if (attempt < MAX_ATTEMPTS) await sleep(3000 * attempt);
    }
  }
  throw lastError || new Error('Gofile upload failed');
}

function writeSummary(result, error) {
  const lines = [];
  lines.push('## Gofile upload');
  lines.push('');
  if (result) {
    lines.push('| Item | Value |');
    lines.push('| --- | --- |');
    lines.push('| Status | ✅ Uploaded |');
    lines.push(`| File | \`${markdownCell(displayName)}\` (${markdownCell(formatBytes(fileSize))}) |`);
    lines.push(`| Gofile link | [${result.fileLink}](${result.fileLink}) |`);
    lines.push(`| Folder link | [${result.folderLink}](${result.folderLink}) |`);
    lines.push(`| Folder code | \`${markdownCell(result.folderCode)}\` |`);
    lines.push(`| Uploaded at | ${new Date().toISOString()} |`);
    if (commit) lines.push(`| Commit | \`${commit.slice(0, 12)}\` |`);
    if (runUrl) lines.push(`| Workflow run | [${runId}](${runUrl}) |`);
    lines.push('');
    lines.push('The APK was uploaded anonymously to Gofile by the workflow using the same API flow as the FlowDM uploader.');
  } else {
    lines.push('| Item | Value |');
    lines.push('| --- | --- |');
    lines.push('| Status | ❌ Upload failed |');
    lines.push(`| File | \`${markdownCell(displayName)}\` (${markdownCell(formatBytes(fileSize))}) |`);
    lines.push(`| Error | ${markdownCell(error?.message || 'Unknown error')} |`);
    lines.push(`| Attempted at | ${new Date().toISOString()} |`);
    if (commit) lines.push(`| Commit | \`${commit.slice(0, 12)}\` |`);
    if (runUrl) lines.push(`| Workflow run | [${runId}](${runUrl}) |`);
    lines.push('');
    lines.push('The Gofile mirror could not be created in this run. The APK is still attached to the GitHub Release and workflow artifact.');
  }
  lines.push('');
  const markdown = lines.join('\n') + '\n';
  if (summaryPath) {
    try {
      fs.appendFileSync(summaryPath, markdown);
    } catch (writeError) {
      console.error(`[gofile] could not write step summary: ${writeError?.message || writeError}`);
    }
  } else {
    console.log('\n' + markdown);
  }
}

function writeOutputs(result, error) {
  if (!outputPath) return;
  try {
    const lines = [
      `gofile_link=${result?.fileLink || ''}`,
      `gofile_folder_link=${result?.folderLink || ''}`,
      `gofile_status=${result ? 'success' : 'failed'}`,
      `gofile_error=${error ? markdownCell(error.message || 'Unknown error').replace(/[\r\n]/g, ' ') : ''}`,
    ];
    fs.appendFileSync(outputPath, lines.join('\n') + '\n');
  } catch (writeError) {
    console.error(`[gofile] could not write step outputs: ${writeError?.message || writeError}`);
  }
}

let result = null;
let failure = null;
try {
  result = await runUpload();
} catch (error) {
  failure = error instanceof Error ? error : new Error(String(error));
  console.error(`[gofile] upload failed: ${failure.message}`);
}
writeSummary(result, failure);
writeOutputs(result, failure);
process.exit(result ? 0 : 1);

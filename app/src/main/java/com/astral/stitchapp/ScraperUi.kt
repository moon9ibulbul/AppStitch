package com.astral.stitchapp

import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.viewinterop.AndroidView
import com.astral.stitchapp.ui.theme.ModernProgressBar
import org.json.JSONObject
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.io.BufferedReader
import java.io.InputStreamReader
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.AllowOrDeny
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ScraperScripts {
    private val COMMON_SCRIPTS = """
        function log(msg) {
            console.log("[Scraper] " + msg);
            if (window.Android && window.Android.log) { window.Android.log(msg); }
        }

        const loadCryptoJS = () => {
            return new Promise((resolve, reject) => {
                if (typeof CryptoJS !== 'undefined') { resolve(); return; }
                const script = document.createElement('script');
                script.src = 'https://cdnjs.cloudflare.com/ajax/libs/crypto-js/4.1.1/crypto-js.min.js';
                script.onload = () => resolve();
                script.onerror = () => reject(new Error('Failed to load CryptoJS'));
                document.head.appendChild(script);
            });
        };

        const sleep = (ms) => new Promise(resolve => setTimeout(resolve, ms));
    """.trimIndent()


    val RIDIBOOKS = """
    (function() {
        'use strict';
        $COMMON_SCRIPTS

        window.runScraper = async function() {
            log("Starting Ridibooks Scraper...");
            try {
                const bookIdMatch = location.pathname.match(/\/(?:books|webtoon)\/(\d+)/);
                if (!bookIdMatch) { log("Could not detect Book ID from URL"); return; }
                const bookId = bookIdMatch[1];
                log("Book ID: " + bookId);

                const response = await fetch('https://ridibooks.com/api/web-viewer/generate', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ book_id: String(bookId) })
                });

                if (!response.ok) throw new Error("HTTP " + response.status);
                const json = await response.json();
                if (!json.success || !json.data || !json.data.pages) throw new Error("Invalid API response");

                const images = json.data.pages.map(p => p.src);
                const result = {
                    title: document.title.replace(" - Ridibooks", "").trim(),
                    images: images,
                    cookie: document.cookie
                };
                Android.onImagesFound(JSON.stringify(result));
            } catch(e) { log("Error: " + e.message); }
        };
    })();
    """.trimIndent()

    val BOMTOON = """
    (function() {
        'use strict';
        $COMMON_SCRIPTS

        async function getAuthToken() {
            const resp = await fetch("/api/auth/session");
            const data = await resp.json();
            return data.user ? data.user.accessToken.token : null;
        }

        async function apiReq(url, method, dataPost) {
            const authToken = await getAuthToken();
            const headers = {
                "x-balcony-id": location.host.includes(".tw") ? "BOMTOON_TW" : "BOMTOON_COM",
                "x-balcony-timezone": location.host.includes(".tw") ? "Asia/Taipei" : "Asia/Seoul",
                "x-platform": "WEB",
                "accept": "application/json"
            };
            if (method === "POST") headers["Content-Type"] = "application/json";
            if (authToken) headers.authorization = "Bearer " + authToken;
            const resp = await fetch(url, { headers, method, body: dataPost ? JSON.stringify(dataPost) : null });
            return await resp.json();
        }

        async function decryptScramble(cipherText, keyStr) {
            const ivStr = keyStr.substring(0, 16);
            const key = CryptoJS.enc.Utf8.parse(keyStr);
            const iv = CryptoJS.enc.Utf8.parse(ivStr);
            const decrypted = CryptoJS.AES.decrypt(cipherText, key, {
                iv: iv,
                mode: CryptoJS.mode.CBC,
                padding: CryptoJS.pad.Pkcs7
            });
            return JSON.parse(decrypted.toString(CryptoJS.enc.Utf8));
        }

        window.grabApiData = async function() {
            log("Bomtoon: Grabbing API data...");
            try {
                await loadCryptoJS();
                const nextData = JSON.parse(document.getElementById("__NEXT_DATA__").innerHTML);
                const buildId = nextData.buildId;
                const pathName = location.pathname;
                const urlParam = pathName.match(/\/viewer\/(.+?)\/(.+?)(\/|${"$"})/);
                if (!urlParam) throw new Error("Could not parse URL parameters");

                const queryParam = new URLSearchParams();
                queryParam.append("alias", urlParam[1]);
                queryParam.append("epAlias", urlParam[2]);

                const dataUrl = `/_next/data/${"$"}{buildId}${"$"}{pathName}.json?${"$"}{queryParam.toString()}`;
                const resp = await fetch(dataUrl, { headers: { "X-Nextjs-Data": 1 } });
                const json = await resp.json();
                const episodeData = json.pageProps.episodeData ? json.pageProps.episodeData.result : null;

                let episodeInfo;
                if (!episodeData) {
                    log("Fallback to direct API...");
                    const apiEndpoint = `/api/balcony-api-v2/contents${"$"}{pathName}?isNotLoginAdult=false`;
                    const apiResp = await apiReq(apiEndpoint, "GET");
                    if (!apiResp.data) throw new Error("API failed");
                    episodeInfo = apiResp.data;
                } else {
                    episodeInfo = episodeData;
                }

                // Get Scramble Key
                const keyApi = "/api/balcony-api-v2/contents/images/" + urlParam[1] + "/" + urlParam[2];
                const keyResp = await apiReq(keyApi, "POST", { line: episodeInfo.images[0].line });
                const scrambleKey = keyResp.data || "thisisBalconyScrambledKey1234!@#";

                const scrapedImages = [];
                const total = episodeInfo.images.length;
                for (let i = 0; i < total; i++) {
                    const img = episodeInfo.images[i];
                    log(`Processing index ${"$"}{i+1}/${"$"}{total}...`);
                    let url = img.imagePath;
                    if (img.point || img.line) {
                        try {
                            const scrambleIndex = await decryptScramble(img.point, scrambleKey);
                            url += "#scramble=" + encodeURIComponent(JSON.stringify({
                                scrambleIndex: scrambleIndex,
                                width: img.width,
                                defaultHeight: img.defaultHeight,
                                height: img.height
                            }));
                        } catch(e) { log(`Unscramble error on img ${"$"}{i+1}: ` + e.message); }
                    }
                    scrapedImages.push(url);
                }
                window._scrapedImages = scrapedImages;
                log("Bomtoon: " + window._scrapedImages.length + " images grabbed!");
            } catch(e) { log("Error grabbing API data: " + e.message); }
        };

        window.runScraper = async function() {
            log("Starting Bomtoon Scraper...");
            if (!window._scrapedImages) {
                await window.grabApiData();
            }
            try {
                if (!window._scrapedImages || window._scrapedImages.length === 0) {
                    throw new Error("No images found.");
                }

                const result = {
                    title: document.title.trim(),
                    images: window._scrapedImages
                };
                Android.onImagesFound(JSON.stringify(result));
            } catch(e) { log("Error: " + e.message); }
        };
    })();
    """.trimIndent()


    val LEZHIN = """
    (function() {
        'use strict';
        $COMMON_SCRIPTS

        window._lzState = window._lzState || {
            baseTemplate: null,
            availableIndexes: new Set(),
            shuffleKeys: new Map()
        };
        const state = window._lzState;

        function tryRecordUrl(url) {
            if (!url || typeof url !== 'string') return;
            if (url.includes('ccdn.lezhin.com') || url.includes('/banners/')) return;
            const m = url.match(/[a-z0-9]+cdn\.lezhin\.com\/.*?\/(\d+)\.(webp|jpe?g|png|jxl)(?:\?.*)?${"$"}/i);
            if (!m) return;

            const idx = parseInt(m[1]);
            state.availableIndexes.add(idx);

            if (!state.baseTemplate) {
                const tm = url.match(/(.*\/)(\d+)(\.(?:webp|jpg|jpeg|png|jxl))(.*)${"$"}/i);
                if (tm) {
                    state.baseTemplate = tm[1] + '__IDX__' + tm[3] + tm[4];
                    log("Base URL captured: " + state.baseTemplate);
                }
            }
        }

        function installInterceptors() {
            if (window._lzInterceptorsInstalled) return;
            window._lzInterceptorsInstalled = true;

            const imgSrcDesc = Object.getOwnPropertyDescriptor(HTMLImageElement.prototype, 'src');
            if (imgSrcDesc && imgSrcDesc.set) {
                const origSet = imgSrcDesc.set;
                Object.defineProperty(HTMLImageElement.prototype, 'src', {
                    set(v) { tryRecordUrl(v); return origSet.call(this, v); },
                    get: imgSrcDesc.get,
                    configurable: true
                });
            }
            const origFetch = window.fetch;
            window.fetch = function(input) {
                try { tryRecordUrl(typeof input === 'string' ? input : input && input.url); } catch {}
                return origFetch.apply(this, arguments);
            };
            const origOpen = XMLHttpRequest.prototype.open;
            XMLHttpRequest.prototype.open = function(method, url) {
                try { tryRecordUrl(url); } catch {}
                return origOpen.apply(this, arguments);
            };
            document.querySelectorAll('img').forEach(img => tryRecordUrl(img.src || img.currentSrc));
        }

        function extractShuffleKeys() {
            const html = document.documentElement.innerHTML;
            const patterns = [
                /\\"path\\":\\"([^"\\]+)\\",\\"cutType\\":\\"contents\\",\\"shuffleKey\\":(\d+|\\"?${'$'}undefined\\"?)/g,
                /"path"\s*:\s*"([^"]+)",\s*"cutType"\s*:\s*"contents",\s*"shuffleKey"\s*:\s*(\d+|"${'$'}undefined"|null)/g,
            ];
            for (const pat of patterns) {
                let m;
                while ((m = pat.exec(html)) !== null) {
                    const path = m[1].replace(/\\+/g, '');
                    const rawKey = m[2].replace(/["\\]/g, '').replace('${'$'}undefined', '').trim();
                    const idxMatch = path.split('/').pop().match(/^(\d+)/);
                    if (!idxMatch) continue;
                    const index = parseInt(idxMatch[1]);
                    state.shuffleKeys.set(index, rawKey || null);
                }
                if (state.shuffleKeys.size > 0) break;
            }
            log("Lezhin: Extraction found " + state.shuffleKeys.size + " keys.");
            return state.shuffleKeys.size;
        }

        installInterceptors();

        window.fetchAll = async function() {
            log("Lezhin: Scanning... " + state.shuffleKeys.size + " keys, " + state.availableIndexes.size + " indexes found.");
            const nKeys = extractShuffleKeys();
            if (nKeys === 0 && state.availableIndexes.size === 0) {
                log("No data found. Scroll down to trigger lazy loading.");
                return;
            }

            const maxIdx = Math.max(
                state.shuffleKeys.size ? Math.max(...state.shuffleKeys.keys()) : 0,
                state.availableIndexes.size ? Math.max(...state.availableIndexes) : 0
            );

            if (maxIdx === 0) {
                log("Could not determine max index.");
                return;
            }

            const images = [];
            for (let i = 1; i <= maxIdx; i++) {
                let url = state.baseTemplate ? state.baseTemplate.replace('__IDX__', String(i)) : null;
                const key = state.shuffleKeys.get(i);
                if (url) {
                    if (key) url += "#shuffleKey=" + key;
                    images.push(url);
                }
            }
            window._scrapedImages = images;
            log("Synthesized " + images.length + " images up to index " + maxIdx);
        };

        window.runScraper = async function() {
            log("Starting Lezhin Scraper...");
            if (!window._scrapedImages) await window.fetchAll();
            try {
                if (!window._scrapedImages || window._scrapedImages.length === 0) {
                    throw new Error("No images found.");
                }
                const result = {
                    title: document.title.replace(/\s*-\s*Lezhin.*${"$"}/i, '').trim(),
                    images: window._scrapedImages,
                    cookie: document.cookie
                };
                Android.onImagesFound(JSON.stringify(result));
            } catch(e) { log("Error: " + e.message); }
        };
    })();
    """.trimIndent()

    val MRBLUE = """
    (function() {
        'use strict';
        $COMMON_SCRIPTS

        const ORDER = [29, 15, 24, 8, 4, 26, 0, 12, 14, 23, 17, 1, 9, 5, 20, 28,
        11, 6, 19, 2, 16, 21, 30, 27, 25, 13, 7, 18, 3, 10, 22, 31];

        function deobfuscate(data) {
            const n = data.length;
            const out = new Uint8Array(n);
            let f = 0;
            while (f < n - 32) {
                for (let e = 0; e < 32; e++) {
                    out[f + e] = data[f + ORDER[e]] ^ 0xFF;
                }
                f += 32;
            }
            for (let i = f; i < n; i++) {
                out[i] = data[i] ^ 0xFF;
            }
            return out;
        }

        function isKnownHeader(view) {
            const isJpeg = view[0] === 0xFF && view[1] === 0xD8;
            const isPng = view[0] === 0x89 && view[1] === 0x50 && view[2] === 0x4E && view[3] === 0x47;
            const isGif = view[0] === 0x47 && view[1] === 0x49 && view[2] === 0x46;
            const isWebp = view[0] === 0x52 && view[1] === 0x49 && view[2] === 0x46 && view[3] === 0x46 &&
                           view[8] === 0x57 && view[9] === 0x45 && view[10] === 0x42 && view[11] === 0x50;
            return isJpeg || isPng || isGif || isWebp;
        }

        async function decodeArrayBufferBuffer(buffer) {
            try {
                const view = new Uint8Array(buffer);
                if (isKnownHeader(view)) {
                    return buffer;
                }
                const decodedData = deobfuscate(view);
                const dView = new Uint8Array(decodedData.buffer);
                if (isKnownHeader(dView)) {
                    return decodedData.buffer;
                }
                return buffer;
            } catch (e) {
                log("Decode error: " + e.message);
                return buffer;
            }
        }

        function bufferToBase64(buffer, mimeType) {
            let binary = '';
            const bytes = new Uint8Array(buffer);
            const len = bytes.byteLength;
            const chunkSize = 0x8000;
            for (let i = 0; i < len; i += chunkSize) {
                binary += String.fromCharCode.apply(null, bytes.subarray(i, i + chunkSize));
            }
            return "data:" + (mimeType || "image/jpeg") + ";base64," + btoa(binary);
        }

        const API_BASE = 'https://viewer.mrblue.com';
        const ENDPOINT = {
            sd: 'https://comics-c.mrblue.com',
            hd: 'https://comicshd-c.mrblue.com',
        };
        const API_RE = /\/contents\/access\/([^/?#]+)\/(\d+)/;

        window._mrblueState = window._mrblueState || {
            token: (function(){ try { return localStorage.getItem('mrblue_token') || ''; } catch(e){ return ''; } })(),
            channel: 'AW',
            contentId: '',
            episode: '',
            data: null,
            agent: 'daddy-mobile/2.44.0',
            isHooked: false
        };
        const state = window._mrblueState;

        function hasItems(arr) {
            return Array.isArray(arr) && arr.length > 0;
        }

        function extractData(json) {
            if (!json) return null;
            if (hasItems(json.sd) || hasItems(json.hd)) return json;
            if (json.data && (hasItems(json.data.sd) || hasItems(json.data.hd))) return json.data;
            if (json.result && (hasItems(json.result.sd) || hasItems(json.result.hd))) return json.result;
            if (json.response && (hasItems(json.response.sd) || hasItems(json.response.hd))) return json.response;
            if (json.data) {
                const sub = extractData(json.data);
                if (sub) return sub;
            }
            if (json.result) {
                const sub = extractData(json.result);
                if (sub) return sub;
            }
            return null;
        }

        function getStoredToken() {
            if (state.token) return state.token;
            try {
                const cookies = document.cookie.split(';');
                for (const c of cookies) {
                    const parts = c.trim().split('=');
                    if (parts.length >= 2 && /token|auth/i.test(parts[0])) {
                        const v = parts.slice(1).join('=');
                        if (v && v.length > 10) return v;
                    }
                }
            } catch(e) {}
            try {
                const saved = localStorage.getItem('mrblue_token');
                if (saved) return saved;
            } catch(e) {}
            try {
                for (let i = 0; i < localStorage.length; i++) {
                    const k = localStorage.key(i);
                    if (/token|auth/i.test(k)) {
                        const v = localStorage.getItem(k);
                        if (v && v.length > 10) return v;
                    }
                }
                for (let i = 0; i < sessionStorage.length; i++) {
                    const k = sessionStorage.key(i);
                    if (/token|auth/i.test(k)) {
                        const v = sessionStorage.getItem(k);
                        if (v && v.length > 10) return v;
                    }
                }
            } catch(e) {}
            return '';
        }

        function parseHeadersObj(headers) {
            const h = {};
            if (!headers) return h;
            try {
                if (typeof headers.entries === 'function') {
                    for (const [k, v] of headers.entries()) {
                        if (k && v) h[String(k).toLowerCase()] = String(v);
                    }
                } else if (typeof headers.forEach === 'function') {
                    headers.forEach((v, k) => {
                        if (k && v) h[String(k).toLowerCase()] = String(v);
                    });
                } else if (typeof headers === 'object') {
                    for (const k in headers) {
                        if (Object.prototype.hasOwnProperty.call(headers, k)) {
                            const v = headers[k];
                            if (k && v) h[String(k).toLowerCase()] = String(v);
                        }
                    }
                }
            } catch(e) {}
            return h;
        }

        function onApiSeen(url, headers, json) {
            const m = String(url).match(API_RE);
            if (!m) return;
            state.contentId = m[1];
            state.episode = m[2];
            const h = parseHeadersObj(headers);
            const tok = h['mrblue-auth-token'] || h['x-auth-token'];
            if (tok) {
                state.token = tok;
                try { localStorage.setItem('mrblue_token', tok); } catch(e) {}
            }
            if (h['mrblue-channel']) state.channel = h['mrblue-channel'];
            if (h['x-client-agent']) state.agent = h['x-client-agent'];
            const extData = extractData(json);
            if (extData && (hasItems(extData.sd) || hasItems(extData.hd))) state.data = extData;
            log("MrBlue API seen: cid=" + state.contentId + ", ep=" + state.episode + ", tok=" + (state.token ? "yes" : "no"));
            if (window.Android && window.Android.updateProgress) {
                const activeList = state.data ? (hasItems(state.data.hd) ? state.data.hd : (hasItems(state.data.sd) ? state.data.sd : [])) : [];
                const count = activeList.length;
                if (count > 0) {
                    Android.updateProgress(count, count, true);
                }
            }
        }

        function installHooks() {
            if (state.isHooked) return;
            state.isHooked = true;

            const origFetch = window.fetch;
            window.fetch = function(input, init) {
                const url = typeof input === 'string' ? input : (input && input.url ? input.url : '');
                const headers = init && init.headers ? init.headers : (input && input.headers ? input.headers : null);
                const resPromise = origFetch.apply(this, arguments);
                if (url && API_RE.test(url)) {
                    resPromise.then(res => {
                        res.clone().json().then(json => {
                            onApiSeen(url, headers, json);
                        }).catch(() => {});
                    }).catch(() => {});
                }
                return resPromise;
            };

            const XHR = XMLHttpRequest;
            const origOpen = XHR.prototype.open;
            const origSetHeader = XHR.prototype.setRequestHeader;
            const origSend = XHR.prototype.send;

            XHR.prototype.open = function(method, url) {
                this.__mb = { url, headers: {} };
                return origOpen.apply(this, arguments);
            };
            XHR.prototype.setRequestHeader = function(header, value) {
                if (this.__mb) this.__mb.headers[header] = value;
                return origSetHeader.apply(this, arguments);
            };
            XHR.prototype.send = function() {
                if (this.__mb && API_RE.test(this.__mb.url)) {
                    this.addEventListener('load', () => {
                        let json = null;
                        try { json = JSON.parse(this.responseText); } catch (e) {}
                        onApiSeen(this.__mb.url, this.__mb.headers, json);
                    });
                }
                return origSend.apply(this, arguments);
            };
        }

        function authHeaders() {
            const tok = getStoredToken();
            const h = {
                'mrblue-channel': state.channel || 'AW',
                'x-client-agent': state.agent || 'daddy-mobile/2.44.0',
                'x-wasm-support': 'Y',
                'cache-control': 'no-cache',
                'pragma': 'no-cache',
                'Referer': location.href
            };
            if (tok) {
                h['mrblue-auth-token'] = tok;
                h['x-auth-token'] = tok;
            }
            return h;
        }

        async function fetchAccess(contentId, episode) {
            const url = `${"$"}{API_BASE}/home/api/gateway/api/v4/contents/access/${"$"}{contentId}/${"$"}{episode}?channel=${"$"}{state.channel}`;
            const resp = await fetch(url, { headers: authHeaders(), credentials: 'include' });
            if (!resp.ok) throw new Error("HTTP " + resp.status + " " + url);
            return await resp.json();
        }

        function parseUrlParams() {
            const href = location.href;
            const pathname = location.pathname;

            let m = href.match(/\/contents\/access\/([^/?#]+)\/(\d+)/);
            if (m) return { cid: m[1], ep: m[2] };

            m = pathname.match(/\/(wt_[a-zA-Z0-9_-]+)\/(\d+)/);
            if (m) return { cid: m[1], ep: m[2] };

            m = pathname.match(/\/([^\/]+)\/(\d+)/);
            if (m && m[1] !== 'viewer' && m[1] !== 'contents') return { cid: m[1], ep: m[2] };

            try {
                const urlParams = new URLSearchParams(location.search);
                const qCid = urlParams.get('contentId') || urlParams.get('cid') || urlParams.get('content_id');
                const qEp = urlParams.get('episode') || urlParams.get('ep') || urlParams.get('episode_no') || '1';
                if (qCid) return { cid: qCid, ep: qEp };
            } catch(e) {}

            m = href.match(/(wt_[a-zA-Z0-9_-]+)/);
            if (m) {
                const epMatch = href.match(/[\/=&](\d+)(?:[?#&]|$)/);
                return { cid: m[1], ep: epMatch ? epMatch[1] : '1' };
            }

            return { cid: state.contentId || '', ep: state.episode || '1' };
        }

        function findDataInDOM() {
            try {
                for (const key of Object.keys(window)) {
                    if (/data|state|content|viewer/i.test(key) && key !== '_mrblueState') {
                        const val = window[key];
                        const ext = extractData(val);
                        if (ext && (hasItems(ext.sd) || hasItems(ext.hd))) return ext;
                    }
                }
                const scripts = document.querySelectorAll('script');
                for (const s of scripts) {
                    if (s.textContent && (s.textContent.includes('"hd"') || s.textContent.includes('"sd"'))) {
                        try {
                            const json = JSON.parse(s.textContent);
                            const ext = extractData(json);
                            if (ext && (hasItems(ext.sd) || hasItems(ext.hd))) return ext;
                        } catch(e) {
                            const m = s.textContent.match(/(\{.*"(?:hd|sd)"\s*:\s*\[.*\})/);
                            if (m) {
                                try {
                                    const json = JSON.parse(m[1]);
                                    const ext = extractData(json);
                                    if (ext && (hasItems(ext.sd) || hasItems(ext.hd))) return ext;
                                } catch(e2) {}
                            }
                        }
                    }
                }
            } catch(e) {}
            return null;
        }

        function extractTitle() {
            const rawTitle = document.title;
            let cleanTitle = rawTitle;
            if (cleanTitle.includes('|')) {
                cleanTitle = cleanTitle.split('|')[0];
            }
            const parenIndex = cleanTitle.lastIndexOf('(');
            if (parenIndex !== -1) {
                cleanTitle = cleanTitle.substring(0, parenIndex);
            }
            cleanTitle = cleanTitle.replace(/\s+/g, ' ').trim();
            cleanTitle = cleanTitle.replace(/\s*\/\s*/g, ' - ');
            cleanTitle = cleanTitle.replace(/- MrBlue${"$"}/i, '').replace(/미스터블루/g, '').trim();
            return cleanTitle || 'MrBlueComic';
        }

        window.runScraper = async function() {
            log("Starting MrBlue API Scraper...");
            try {
                const parsed = parseUrlParams();
                let cid = state.contentId || parsed.cid;
                let ep = state.episode || parsed.ep;

                log("MrBlue target: cid=" + cid + ", ep=" + ep);

                if (!cid) throw new Error("Could not detect Content ID from page URL");

                let data = extractData(state.data);
                if (!data) {
                    data = findDataInDOM();
                }

                if (!data || (!hasItems(data.hd) && !hasItems(data.sd))) {
                    log("Fetching access data from API (" + cid + " / " + ep + ")...");
                    const rawData = await fetchAccess(cid, ep || '1');
                    data = extractData(rawData);
                }

                if (!data) throw new Error("No image list in API response");

                let list = (data.hd && data.hd.length > 0) ? data.hd : data.sd;
                let q = (data.hd && data.hd.length > 0) ? 'hd' : 'sd';

                if (!list || list.length === 0) {
                    throw new Error("Image list is empty in API response");
                }

                list = [...list].sort((a, b) => a.pn - b.pn);
                log("MrBlue API: Found " + list.length + " pages (" + q.toUpperCase() + ")");

                const dataUrls = new Array(list.length);
                const total = list.length;
                const CONCURRENCY = 6;
                let completed = 0;

                async function fetchAndDecode(i) {
                    const item = list[i];
                    const imgUrl = ENDPOINT[q] + item.path;
                    log("Downloading & deobfuscating page " + (i + 1) + "/" + total + "...");

                    const resp = await fetch(imgUrl, {
                        headers: { 'Referer': 'https://viewer.mrblue.com/', 'Origin': 'https://viewer.mrblue.com' }
                    });
                    if (!resp.ok) throw new Error("Failed to fetch image page " + item.pn + " (HTTP " + resp.status + ")");

                    const buffer = await resp.arrayBuffer();
                    const decodedBuffer = await decodeArrayBufferBuffer(buffer);
                    const mimeType = resp.headers.get('content-type') || 'image/jpeg';
                    const dataUrl = bufferToBase64(decodedBuffer, mimeType);
                    dataUrls[i] = dataUrl;

                    completed++;
                    if (window.Android && window.Android.updateProgress) {
                        Android.updateProgress(completed, total, false);
                    }
                }

                for (let i = 0; i < total; i += CONCURRENCY) {
                    const chunk = [];
                    for (let j = i; j < Math.min(i + CONCURRENCY, total); j++) {
                        chunk.push(fetchAndDecode(j));
                    }
                    await Promise.all(chunk);
                }

                if (window.Android && window.Android.updateProgress) {
                    Android.updateProgress(total, total, true);
                }

                const pageTitle = extractTitle();
                const result = {
                    title: pageTitle,
                    images: dataUrls,
                    cookie: document.cookie
                };

                log("MrBlue: Successfully scraped " + dataUrls.length + " images via API!");
                if (window.Android && window.Android.onImagesFound) {
                    Android.onImagesFound(JSON.stringify(result));
                }
            } catch (e) {
                log("MrBlue Scraper Error: " + e.message);
            }
        };

        installHooks();
    })();
    """.trimIndent()

    val COMIX = """
    (function() {
        'use strict';
        $COMMON_SCRIPTS

        window.runScraper = async function() {
            log("Starting Comix Scraper...");
            const sleep = (ms) => new Promise(r => setTimeout(r, ms));
            try {
                let pages = [];
                const extractEvent = new CustomEvent('cdl:extract-pages', { detail: {} });
                window.dispatchEvent(extractEvent);
                if (extractEvent.detail && Array.isArray(extractEvent.detail.pages) && extractEvent.detail.pages.length > 0) {
                    pages = extractEvent.detail.pages.map(p => p.src).filter(Boolean);
                    log("Extracted " + pages.length + " pages via cdl:extract-pages bridge!");
                }

                if ((!pages || pages.length === 0) && Array.isArray(window.__cdlPages) && window.__cdlPages.length > 0) {
                    pages = window.__cdlPages.map(p => p.src || p).filter(Boolean);
                    log("Extracted " + pages.length + " pages via window.__cdlPages!");
                }

                if (!pages || pages.length === 0) {
                    try {
                        for (const k of ['reader.default.v3', 'reader.webtoon.v3']) {
                            const v = JSON.parse(localStorage.getItem(k) || 'null') || { state: {}, version: 0 };
                            v.state = Object.assign({}, v.state, { preload: 'all' });
                            localStorage.setItem(k, JSON.stringify(v));
                        }
                    } catch (_) {}

                    const slots = Array.from(document.querySelectorAll('.rpage-page'));
                    if (slots.length > 0) {
                        log("Found " + slots.length + " .rpage-page slots, mounting all images...");
                        for (let i = 0; i < slots.length; i++) {
                            const slot = slots[i];
                            slot.setAttribute('data-page', String(i + 1));
                            let img = slot.querySelector('img.rpage-page__img[src]:not([src=""])') || slot.querySelector('img[src]:not([src=""])');
                            if (!img) {
                                try { slot.scrollIntoView({ behavior: 'instant', block: 'center' }); } catch (_) {}
                                for (let wait = 0; wait < 25; wait++) {
                                    await sleep(120);
                                    img = slot.querySelector('img.rpage-page__img[src]:not([src=""])') || slot.querySelector('img[src]:not([src=""])');
                                    if (img && (img.currentSrc || img.src)) break;
                                }
                            }
                            if (window.Android && window.Android.updateProgress) {
                                window.Android.updateProgress(i + 1, slots.length, false);
                            }
                        }
                        pages = slots.map(s => {
                            const im = s.querySelector('img.rpage-page__img') || s.querySelector('img');
                            return im ? (im.currentSrc || im.src || im.getAttribute('data-src') || '') : '';
                        }).filter(src => /^https?:\/\//i.test(src) && !src.includes('data:image'));
                        log("Mounted and extracted " + pages.length + " / " + slots.length + " slot images.");
                    }
                }

                if (!pages || pages.length === 0) {
                    const imgs = Array.from(document.querySelectorAll('img.rpage-page__img, .rpage-page img'))
                        .map(img => img.currentSrc || img.src || img.getAttribute('data-src'))
                        .filter(src => src && /^https?:\/\//i.test(src) && !src.includes('data:image'));
                    pages = Array.from(new Set(imgs));
                }

                if (!pages || pages.length === 0) {
                    throw new Error("No images found. Open a chapter on comix.to or use the in-page Comix Downloader buttons.");
                }

                if (window.Android && window.Android.updateProgress) {
                    window.Android.updateProgress(pages.length, pages.length, true);
                }

                const result = {
                    title: document.title.replace(" | Comix", "").trim() || "Comix Chapter",
                    images: pages,
                    cookie: document.cookie
                };

                if (window.Android && window.Android.onImagesFound) {
                    window.Android.onImagesFound(JSON.stringify(result));
                }
            } catch(e) {
                log("Error: " + e.message);
            }
        };
    })();
    """.trimIndent()

    val KAKAOPAGE = """
    (function() {
        'use strict';
        $COMMON_SCRIPTS

        const BFF_HOST = 'bff-page.kakao.com';
        const API_PATH = '/api/gateway/api/v1/viewer/data';

        window._kpState = window._kpState || {
            items: new Map(),
            orderedNos: [],
            titleHint: null,
            lastRequest: null,
            refreshing: null
        };
        const state = window._kpState;

        function safeParse(jsonText) {
            try { return JSON.parse(jsonText); } catch(e) { return null; }
        }

        // Mendukung dua bentuk data:
        // 1. Respons BFF mentah (snake_case): viewer_data.download_data.members.{sAtsServerUrl, encrypted, files[].{no, secureUrl, key}}
        // 2. Bentuk hasil mapping frontend (camelCase): viewerData.imageDownloadData.{isEncrypted, files[].{no, secureUrl, decryptKey}}
        function extractFilesFromRestAPI(jsonObj) {
            try {
                if (!jsonObj || typeof jsonObj !== 'object') return null;

                const root = (jsonObj.data && (jsonObj.data.viewer_data || jsonObj.data.viewerData))
                    ? jsonObj.data
                    : jsonObj;

                const title = (root.item && root.item.title) || null;
                const viewer = root.viewer_data || root.viewerData;
                if (!viewer || typeof viewer !== 'object') return null;

                // Bentuk mentah BFF: download_data.members
                const dd = viewer.download_data || viewer.downloadData;
                if (dd && dd.members) {
                    const m = dd.members;
                    const base = String(m.sAtsServerUrl || m.atsServerUrl || '').replace(/^http:\/\//, 'https://');
                    const isEncrypted = m.encrypted === true;
                    const files = (m.files || []).map(f => {
                        const u = f.secureUrl || f.secure_url || '';
                        return {
                            no: f.no,
                            url: /^https?:\/\//i.test(u) ? u : base + u,
                            decryptKey: f.key || f.decryptKey || '',
                            isEncrypted: isEncrypted
                        };
                    }).filter(f => f.no != null && f.url);
                    return { title, files };
                }

                // Bentuk camelCase: imageDownloadData
                const id = viewer.imageDownloadData || viewer.image_download_data;
                if (id && Array.isArray(id.files)) {
                    const isEncrypted = id.isEncrypted === true || id.encrypted === true;
                    const files = id.files.map(f => ({
                        no: f.no,
                        url: f.secureUrl || f.secure_url || f.url || '',
                        decryptKey: f.decryptKey || f.key || '',
                        isEncrypted: isEncrypted
                    })).filter(f => f.no != null && f.url);
                    return { title, files };
                }

                return null;
            } catch (err) {
                return null;
            }
        }

        function addFiles(list) {
            let added = 0;
            let updated = 0;
            for (const item of list) {
                if (!item || item.no == null || !item.url) continue;
                const key = Number(item.no);
                if (!Number.isFinite(key)) continue;
                const existing = state.items.get(key);
                const nextKey = item.decryptKey || '';
                const nextEnc = !!item.isEncrypted;
                if (!existing) {
                    state.items.set(key, {
                        no: key,
                        url: item.url,
                        decryptKey: nextKey,
                        isEncrypted: nextEnc
                    });
                    added++;
                } else if (existing.url !== item.url || existing.decryptKey !== nextKey || existing.isEncrypted !== nextEnc) {
                    existing.url = item.url;
                    existing.decryptKey = nextKey;
                    existing.isEncrypted = nextEnc;
                    updated++;
                }
            }
            state.orderedNos = Array.from(state.items.keys()).sort((a, b) => a - b);
            if (window.Android && window.Android.updateProgress) {
                window.Android.updateProgress(state.items.size, state.items.size, true);
            }
            return { added, updated };
        }

        function ingestObject(obj) {
            const result = extractFilesFromRestAPI(obj);
            if (result && result.files && result.files.length) {
                if (result.title && state.titleHint && result.title !== state.titleHint) {
                    state.items.clear();
                    state.orderedNos = [];
                }
                if (result.title) state.titleHint = result.title;
                addFiles(result.files);
                const encCount = result.files.filter(f => f.isEncrypted && f.decryptKey).length;
                log("Detected KakaoPage viewer data: " + result.files.length + " files" + (encCount > 0 ? " (" + encCount + " AES-GCM encrypted)" : "") + ". Title: " + (result.title || "Unknown"));
                return true;
            }
            return false;
        }

        function detectAndIngest(text) {
            if (!text) return;
            if (
                text.indexOf('"viewer_data"') === -1 &&
                text.indexOf('"viewerData"') === -1 &&
                text.indexOf('"imageDownloadData"') === -1 &&
                text.indexOf('"download_data"') === -1
            ) {
                return;
            }
            const obj = safeParse(text);
            if (obj) ingestObject(obj);
        }

        function refreshViewerData() {
            if (!state.lastRequest || typeof window._kpOrigFetch !== 'function') return Promise.resolve(false);
            if (state.refreshing) return state.refreshing;
            const req = state.lastRequest;
            state.refreshing = (async () => {
                try {
                    const resp = await window._kpOrigFetch(req.input, req.init);
                    if (!resp || !resp.ok) return false;
                    const txt = await resp.text();
                    const obj = safeParse(txt);
                    if (!obj) return false;
                    return ingestObject(obj);
                } catch (e) {
                    return false;
                } finally {
                    state.refreshing = null;
                }
            })();
            return state.refreshing;
        }

        window._kpTokens = window._kpTokens || {};

        function captureHeaders(headers) {
            if (!headers) return;
            try {
                if (typeof headers.forEach === 'function') {
                    headers.forEach((v, k) => {
                        if (k && v && (k.toLowerCase().includes('cookie') || k.toLowerCase().includes('auth') || k.toLowerCase().includes('token') || k.startsWith('_k') || k.startsWith('T_'))) {
                            window._kpTokens[k] = v;
                        }
                    });
                } else if (typeof headers === 'object') {
                    for (const [k, v] of Object.entries(headers)) {
                        if (k && v && (k.toLowerCase().includes('cookie') || k.toLowerCase().includes('auth') || k.toLowerCase().includes('token') || k.startsWith('_k') || k.startsWith('T_'))) {
                            window._kpTokens[k] = v;
                        }
                    }
                }
            } catch(e) {}
        }

        function getExtraTokens() {
            const list = [];
            try {
                for (let i = 0; i < localStorage.length; i++) {
                    const k = localStorage.key(i);
                    if (k && (k.startsWith('_kp') || k.startsWith('_ka') || k.startsWith('T_') || k.toLowerCase().includes('token') || k.toLowerCase().includes('auth'))) {
                        const v = localStorage.getItem(k);
                        if (v && typeof v === 'string' && v.length < 3000) {
                            list.push(k + '=' + v);
                        }
                    }
                }
            } catch(e) {}
            try {
                for (let i = 0; i < sessionStorage.length; i++) {
                    const k = sessionStorage.key(i);
                    if (k && (k.startsWith('_kp') || k.startsWith('_ka') || k.startsWith('T_') || k.toLowerCase().includes('token') || k.toLowerCase().includes('auth'))) {
                        const v = sessionStorage.getItem(k);
                        if (v && typeof v === 'string' && v.length < 3000) {
                            list.push(k + '=' + v);
                        }
                    }
                }
            } catch(e) {}
            if (window._kpTokens) {
                for (const [k, v] of Object.entries(window._kpTokens)) {
                    if (k.toLowerCase() === 'cookie') {
                        list.push(v);
                    } else if (k.toLowerCase() === 'authorization') {
                        list.push('Authorization=' + v);
                    } else {
                        list.push(k + '=' + v);
                    }
                }
            }
            return list.join('; ');
        }

        function installHooks() {
            if (window._kpHooksInstalled) return;
            window._kpHooksInstalled = true;

            const _fetch = window.fetch;
            window._kpOrigFetch = _fetch;
            window.fetch = async function(input, init) {
                try {
                    if (init && init.headers) captureHeaders(init.headers);
                    if (input && input.headers) captureHeaders(input.headers);
                    const url = (typeof input === 'string') ? input : (input?.url || '');
                    const isTarget = url.includes(BFF_HOST) && url.includes(API_PATH);
                    if (isTarget) {
                        state.lastRequest = { input: input, init: init };
                    }
                    const resp = await _fetch.apply(this, arguments);
                    if (isTarget) {
                        resp.clone().text().then(detectAndIngest).catch(()=>{});
                    }
                    return resp;
                } catch (e) {
                    return _fetch.apply(this, arguments);
                }
            };

            const origOpen = XMLHttpRequest.prototype.open;
            const origSend = XMLHttpRequest.prototype.send;
            const origSetHeader = XMLHttpRequest.prototype.setRequestHeader;
            XMLHttpRequest.prototype.setRequestHeader = function(header, value) {
                if (header && value && (header.toLowerCase().includes('auth') || header.toLowerCase().includes('cookie') || header.toLowerCase().includes('token') || header.startsWith('_k') || header.startsWith('T_'))) {
                    window._kpTokens = window._kpTokens || {};
                    window._kpTokens[header] = value;
                }
                return origSetHeader.apply(this, arguments);
            };
            XMLHttpRequest.prototype.open = function(method, url) {
                this._kakaoTarget = (typeof url === 'string' && url.includes(BFF_HOST) && url.includes(API_PATH));
                this._kakaoUrl = url;
                this._kakaoMethod = method;
                return origOpen.apply(this, arguments);
            };
            XMLHttpRequest.prototype.send = function(body) {
                if (this._kakaoTarget) {
                    const reqInit = { method: this._kakaoMethod, credentials: 'include' };
                    if (body !== undefined && body !== null) reqInit.body = body;
                    state.lastRequest = { input: this._kakaoUrl, init: reqInit };
                    this.addEventListener('readystatechange', function() {
                        try {
                            if (this.readyState === 4 && (this.status >= 200 && this.status < 300)) {
                                detectAndIngest(this.responseText);
                            }
                        } catch(e) {}
                    });
                }
                return origSend.apply(this, arguments);
            };
        }

        installHooks();

        window.runScraper = async function() {
            log("Starting KakaoPage Scraper...");
            try {
                if (!state.items || state.items.size === 0) {
                    log("No images detected yet. Opening/browsing viewer episode required.");
                    throw new Error("No images detected. Please open an episode in KakaoPage viewer first.");
                }

                const hasEncrypted = state.orderedNos.some(no => {
                    const it = state.items.get(no);
                    return it && it.isEncrypted;
                });
                if (hasEncrypted && state.lastRequest) {
                    log("Refreshing KakaoPage viewer keys...");
                    await refreshViewerData();
                }

                const orderedUrls = state.orderedNos.map(no => {
                    const item = state.items.get(no);
                    if (item.isEncrypted && item.decryptKey) {
                        const sep = item.url.includes('#') ? '&' : '#';
                        return item.url + sep + 'kpEnc=1&kpKey=' + encodeURIComponent(item.decryptKey);
                    }
                    return item.url;
                });
                const title = state.titleHint || document.title.replace(" - 카카오페이지", "").trim() || "KakaoPage Episode";

                // Request freshest cookies from AstralCookieBridge extension
                window.dispatchEvent(new CustomEvent('astral:request-cookies'));
                await new Promise(r => setTimeout(r, 400));

                let extCookies = (document.documentElement ? document.documentElement.getAttribute('data-astral-cookies') : null) || window.__ASTRAL_COOKIES__ || '';
                let docCookie = document.cookie || '';
                let extraTokens = getExtraTokens();

                let cookieParts = [];
                if (docCookie) cookieParts.push(docCookie);
                if (extraTokens) cookieParts.push(extraTokens);
                if (extCookies) cookieParts.push(extCookies);
                let cookieStr = cookieParts.join('; ');

                const result = {
                    title: title,
                    images: orderedUrls,
                    cookie: cookieStr
                };
                log("KakaoPage: Successfully scraped " + orderedUrls.length + " images!");
                if (window.Android && window.Android.onImagesFound) {
                    window.Android.onImagesFound(JSON.stringify(result));
                }
            } catch(e) {
                log("Error: " + e.message);
            }
        };
    })();
    """.trimIndent()

    val KUAIKAN = """
    (function() {
        'use strict';
        $COMMON_SCRIPTS

        window.runScraper = async function() {
            log("Generating KuaikanManhua Cookie...");
            try {
                window.dispatchEvent(new CustomEvent('astral:request-cookies'));
                await sleep(400);

                let extCookies = (document.documentElement ? document.documentElement.getAttribute('data-astral-cookies') : null) || window.__ASTRAL_COOKIES__ || '';
                let docCookie = document.cookie || '';

                let cookieParts = [];
                if (docCookie) cookieParts.push(docCookie);
                if (extCookies) cookieParts.push(extCookies);
                let cookieStr = cookieParts.join('; ');

                const result = {
                    title: document.title || "KuaikanManhua",
                    images: [],
                    cookie: cookieStr
                };
                if (window.Android && window.Android.onImagesFound) {
                    window.Android.onImagesFound(JSON.stringify(result));
                }
            } catch(e) {
                log("Error: " + e.message);
            }
        };
    })();
    """.trimIndent()

    val TAPPYTOON = """
    (function() {
        'use strict';
        $COMMON_SCRIPTS

        function getEpisodeIdFromUrl() {
            const match = window.location.pathname.match(/\/chapters\/(\d+)/) ||
                          window.location.pathname.match(/\/(?:chapter[s]?|book\/[^\/]+)\/(\d+)/i);
            return match ? match[1] : null;
        }

        function findChapterData(obj, url) {
            if (!obj || typeof obj !== 'object') return null;

            const episodeId = getEpisodeIdFromUrl();
            if (episodeId && url && !url.includes(episodeId)) {
                return null;
            }

            const filesArray = Array.isArray(obj.files)
                ? obj.files
                : (obj.data && Array.isArray(obj.data.files) ? obj.data.files : null);

            if (filesArray) {
                const validFiles = filesArray.filter(f => f && f.url && f.sortKey !== undefined);
                if (validFiles.length > 0) {
                    const sortedImages = [...validFiles].sort((a, b) => a.sortKey - b.sortKey);
                    return {
                        images: sortedImages.map(f => ({
                            ord: f.sortKey,
                            downloadUrl: f.url
                        })),
                        title: document.title || ('Chapter ' + (episodeId || '')).trim(),
                        episodeId: episodeId
                    };
                }
            }
            return null;
        }

        function onChapterDataFound(found) {
            if (!found || !found.images || found.images.length === 0) return;
            window._tappyCapturedData = found;
            log("Detected Tappytoon chapter data: " + found.images.length + " pages.");
            if (window.Android && window.Android.updateProgress) {
                window.Android.updateProgress(found.images.length, found.images.length, true);
            }
        }

        if (!window._tappyHooksInstalled) {
            window._tappyHooksInstalled = true;
            window._tappyCapturedData = window._tappyCapturedData || null;

            const originalOpen = XMLHttpRequest.prototype.open;
            XMLHttpRequest.prototype.open = function(method, url) {
                this.addEventListener('load', function() {
                    try {
                        const res = JSON.parse(this.responseText);
                        const reqUrl = typeof url === 'string' ? url : (url && url.toString ? url.toString() : '');
                        const found = findChapterData(res, reqUrl);
                        if (found) onChapterDataFound(found);
                    } catch (e) {}
                });
                return originalOpen.apply(this, arguments);
            };

            const originalFetch = window.fetch;
            window.fetch = async function(...args) {
                const response = await originalFetch.apply(this, args);
                try {
                    const reqUrl = typeof args[0] === 'string' ? args[0] : (args[0] && args[0].url ? args[0].url : '');
                    const clone = response.clone();
                    clone.json().then(data => {
                        const found = findChapterData(data, reqUrl);
                        if (found) onChapterDataFound(found);
                    }).catch(() => {});
                } catch (e) {}
                return response;
            };
        } else if (window._tappyCapturedData && window._tappyCapturedData.images && window._tappyCapturedData.images.length > 0) {
            if (window.Android && window.Android.updateProgress) {
                window.Android.updateProgress(window._tappyCapturedData.images.length, window._tappyCapturedData.images.length, true);
            }
        }

        window.runScraper = async function() {
            log("Starting Tappytoon Scraper...");
            try {
                const captured = window._tappyCapturedData;
                if (!captured || !captured.images || captured.images.length === 0) {
                    const msg = "No chapter data detected yet. Please open a Tappytoon chapter first (e.g. /chapters/123456), or reload the chapter page.";
                    log(msg);
                    throw new Error(msg);
                }

                const orderedUrls = captured.images.map(item => item.downloadUrl).filter(Boolean);
                if (orderedUrls.length === 0) {
                    throw new Error("Captured chapter data contained no image URLs.");
                }

                const episodeId = captured.episodeId || getEpisodeIdFromUrl() || '';
                const rawTitle = (document.title || captured.title || ('Chapter ' + episodeId)).replace(/\s*\|\s*Tappytoon.*$/i, '').trim();
                const title = rawTitle || ('Tappytoon Chapter ' + episodeId).trim();

                window.dispatchEvent(new CustomEvent('astral:request-cookies'));
                await sleep(400);

                let extCookies = (document.documentElement ? document.documentElement.getAttribute('data-astral-cookies') : null) || window.__ASTRAL_COOKIES__ || '';
                let docCookie = document.cookie || '';

                let cookieParts = [];
                if (docCookie) cookieParts.push(docCookie);
                if (extCookies) cookieParts.push(extCookies);
                let cookieStr = cookieParts.join('; ');

                const result = {
                    title: title,
                    images: orderedUrls,
                    cookie: cookieStr
                };
                log("Tappytoon: Successfully scraped " + orderedUrls.length + " images!");
                if (window.Android && window.Android.onImagesFound) {
                    window.Android.onImagesFound(JSON.stringify(result));
                }
            } catch(e) {
                log("Tappytoon Error: " + e.message);
                alert("Tappytoon Error: " + e.message);
            }
        };
    })();
    """.trimIndent()
}

class ScraperJsInterface(
    private val context: android.content.Context? = null,
    private val onResult: (String, List<String>, String) -> Unit,
    private val onLog: (String) -> Unit,
    private val onProgress: ((Int, Int, Boolean) -> Unit)? = null
) {
    @JavascriptInterface
    fun log(msg: String) {
        Log.d("ScraperJS", msg)
        onLog(msg)
    }

    @JavascriptInterface
    fun updateProgress(loaded: Int, total: Int, isReady: Boolean) {
        onProgress?.invoke(loaded, total, isReady)
    }

    @JavascriptInterface
    fun deobfuscateSoJsonV4(jsf: String): String {
        return try {
            com.astral.stitchapp.rawloader.MangaGoSyncManager.decodeSoJsonV4(jsf, context)
        } catch (e: Exception) {
            "ERROR: " + e.message
        }
    }

    @JavascriptInterface
    fun aesDecryptMangago(encryptedBase64: String, keyHex: String, ivHex: String): String {
        return try {
            com.astral.stitchapp.rawloader.MangaGoSyncManager.aesDecryptZeroPadding(encryptedBase64, keyHex, ivHex)
        } catch (e: Exception) {
            "ERROR: " + e.message
        }
    }

    @JavascriptInterface
    fun unscrambleMangagoList(imageList: String, chapterJs: String): String {
        return try {
            com.astral.stitchapp.rawloader.MangaGoSyncManager.unscrambleImageList(imageList, chapterJs, context)
        } catch (e: Exception) {
            imageList
        }
    }

    @JavascriptInterface
    fun fetchUrl(urlString: String): String {
        return try {
            val url = URL(urlString)
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 15000
            conn.readTimeout = 15000
            var cookie = CookieManager.getInstance().getCookie(urlString) ?: ""
            if (urlString.contains("mangago", ignoreCase = true) && !cookie.contains("_m_superu=")) {
                cookie = if (cookie.isNotBlank()) "$cookie; _m_superu=1" else "_m_superu=1"
            }
            if (cookie.isNotBlank()) conn.setRequestProperty("Cookie", cookie)
            conn.setRequestProperty("Referer", "${url.protocol}://${url.host}/")
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Mobile Safari/537.36")

            val reader = BufferedReader(InputStreamReader(conn.inputStream))
            val result = StringBuilder()
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                result.append(line).append("\n")
            }
            reader.close()
            result.toString()
        } catch (e: Exception) {
            "ERROR: " + e.message
        }
    }

    @JavascriptInterface
    fun onImagesFound(jsonStr: String) {
        try {
            val json = JSONObject(jsonStr)
            val title = json.optString("title", "Scraped Content")
            val jsCookie = json.optString("cookie", "")
            val imgArray = json.optJSONArray("images")
            val list = mutableListOf<String>()
            if (imgArray != null) {
                for (i in 0 until imgArray.length()) {
                    list.add(imgArray.getString(i))
                }
            }
            onResult(title, list, jsCookie)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}

@Composable
fun ScraperWebViewDialog(
    url: String,
    script: String,
    onDismiss: () -> Unit,
    onQueueUpdated: () -> Unit = {},
    onScrapeSuccess: (String, List<String>, String) -> Unit
) {
    val useGecko = url.contains("manta", ignoreCase = true) || script.contains("Manta", ignoreCase = true) || script.contains("manta", ignoreCase = true) ||
                   url.contains("kakao", ignoreCase = true) || script.contains("Kakao", ignoreCase = true) || script.contains("kakao", ignoreCase = true) ||
                   url.contains("ridi", ignoreCase = true) || script.contains("Ridi", ignoreCase = true) || script.contains("ridi", ignoreCase = true) ||
                   url.contains("comix", ignoreCase = true) || script.contains("Comix", ignoreCase = true) || script.contains("comix", ignoreCase = true) ||
                   url.contains("kuaikan", ignoreCase = true) || url.contains("kkmh", ignoreCase = true) || script.contains("Kuaikan", ignoreCase = true) ||
                   url.contains("tappytoon", ignoreCase = true) || script.contains("Tappytoon", ignoreCase = true) || script.contains("tappytoon", ignoreCase = true)

    if (useGecko) {
        GeckoScraperDialog(
            url = url,
            script = script,
            onDismiss = onDismiss,
            onQueueUpdated = onQueueUpdated,
            onScrapeSuccess = onScrapeSuccess
        )
    } else {
        StandardWebViewScraperDialog(
            url = url,
            script = script,
            onDismiss = onDismiss,
            onScrapeSuccess = onScrapeSuccess
        )
    }
}

@Composable
private fun GeckoScraperDialog(
    url: String,
    script: String,
    onDismiss: () -> Unit,
    onQueueUpdated: () -> Unit = {},
    onScrapeSuccess: (String, List<String>, String) -> Unit
) {
    val context = LocalContext.current
    val runtime = remember { GeckoRuntime.getDefault(context) }
    val session = remember { GeckoSession() }

    val isComix = url.contains("comix", ignoreCase = true) || script.contains("Comix", ignoreCase = true) || script.contains("comix", ignoreCase = true)
    val isKuaikan = url.contains("kuaikan", ignoreCase = true) || url.contains("kkmh", ignoreCase = true) || script.contains("Kuaikan", ignoreCase = true)
    val isTappytoon = url.contains("tappytoon", ignoreCase = true) || script.contains("Tappytoon", ignoreCase = true) || script.contains("tappytoon", ignoreCase = true)

    var status by remember { mutableStateOf(if (isComix) "Preparing Comix Addon..." else "Loading page...") }

    var loadedCount by remember { mutableIntStateOf(0) }
    var totalCount by remember { mutableIntStateOf(0) }
    var isScrapeReady by remember { mutableStateOf(true) }
    var hasScraped by remember { mutableStateOf(false) }

    var popupSessionState by remember { mutableStateOf<GeckoSession?>(null) }

    fun fixKakaoUrl(targetUrl: String): String {
        if (!targetUrl.contains("kakao.com")) return targetUrl
        var fixed = targetUrl.replace("#webTalkLogin", "")
        if (!fixed.contains("talk_login_error=true")) {
            fixed = if (fixed.contains("?")) "$fixed&talk_login_error=true" else "$fixed?talk_login_error=true"
        }
        return fixed
    }

    LaunchedEffect(runtime, session) {
        try {
            com.astral.stitchapp.rawloader.GeckoCookieBridge.install(context, runtime)
            Log.d("ScraperUi", "Installed GeckoCookieBridge into GeckoRuntime")
        } catch (e: Exception) {
            Log.e("ScraperUi", "Failed to install GeckoCookieBridge into GeckoRuntime", e)
        }
        if (isComix) {
            try {
                val ext = com.astral.stitchapp.rawloader.ComixExtensionManager.installToGecko(
                    context = context,
                    runtime = runtime,
                    mainSession = session,
                    onOpenPopupSession = { popup -> popupSessionState = popup },
                    onStatusUpdate = { msg -> status = msg },
                    onArchiveSaved = { _, queuedCount ->
                        if (queuedCount > 0) {
                            onQueueUpdated()
                        }
                    }
                )
                val ver = com.astral.stitchapp.rawloader.ComixExtensionManager.getInstalledVersion(context)
                status = if (ext != null) {
                    "Comix Addon active (v$ver) — Loading Comix..."
                } else {
                    "Loading Comix..."
                }
            } catch (e: Exception) {
                Log.e("ScraperUi", "Failed to install Comix addon into GeckoRuntime", e)
                status = "Addon error: ${e.message}"
            }
            session.loadUri(url)
        } else if (isTappytoon) {
            try {
                runtime.webExtensionController.ensureBuiltIn(
                    "resource://android/assets/tappytoon_helper/",
                    "tappytoon-helper@astral.stitchapp"
                ).accept(
                    { helperExt ->
                        if (helperExt != null) {
                            try {
                                runtime.webExtensionController.setAllowedInPrivateBrowsing(helperExt, true)
                                runtime.webExtensionController.enable(
                                    helperExt,
                                    org.mozilla.geckoview.WebExtensionController.EnableSource.USER
                                )
                            } catch (_: Exception) {}
                            Log.d("ScraperUi", "Installed Tappytoon helper bridge: ${helperExt.id}")
                        }
                        session.loadUri(url)
                    },
                    { err ->
                        Log.w("ScraperUi", "Tappytoon helper ensureBuiltIn warning: $err")
                        session.loadUri(url)
                    }
                )
            } catch (e: Exception) {
                Log.e("ScraperUi", "Failed to install Tappytoon helper bridge", e)
                session.loadUri(url)
            }
        }
    }

    DisposableEffect(session) {
        onDispose {
            if (isComix) {
                com.astral.stitchapp.rawloader.ComixExtensionManager.closeBackgroundSessions()
            }
            try { session.close() } catch (_: Exception) {}
        }
    }

    val androidVersion = android.os.Build.VERSION.RELEASE
    val model = android.os.Build.MODEL
    val realDeviceUserAgent = "Mozilla/5.0 (Linux; Android $androidVersion; $model) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    val desktopUserAgent = com.astral.stitchapp.rawloader.KuaikanApi.DESKTOP_USER_AGENT
    val activeUserAgent = if (isKuaikan) desktopUserAgent else realDeviceUserAgent

    val buildJsUri: (Boolean) -> String = remember(script) {
        { autoRun ->
            val code = """
                (function() {
                    try {
                        Object.defineProperty(navigator, 'webdriver', { get: () => undefined });
                        Object.defineProperty(navigator, 'languages', { get: () => ['en-US', 'en'] });
                        Object.defineProperty(navigator, 'plugins', { get: () => [1, 2, 3, 4, 5] });
                    } catch(e) {}
                })();
                (function() {
                    if (!window.Android) {
                        window.Android = {
                            log: function(msg) { console.log("[Scraper] " + msg); },
                            updateProgress: function(loaded, total, ready) {
                                location.href = "astralstitch://progress?loaded=" + loaded + "&total=" + total + "&ready=" + ready;
                            },
                            onImagesFound: function(jsonStr) {
                                try {
                                    const parsed = typeof jsonStr === 'string' ? JSON.parse(jsonStr) : jsonStr;
                                    window._scrapedTitle = parsed.title || '';
                                    window._scrapedImages = parsed.images || [];
                                    window._scrapedCookie = parsed.cookie || document.cookie || '';
                                } catch(e) {
                                    window._scrapedTitle = 'Scraped Content';
                                    window._scrapedImages = [];
                                    window._scrapedCookie = document.cookie || '';
                                }
                                location.href = "astralstitch://result";
                            }
                        };
                    }
                })();
                $script
                ${if (autoRun) "if (window.runScraper) { window.runScraper(); }" else ""}
            """.trimIndent()
            "javascript:" + android.net.Uri.encode(code)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier.fillMaxSize().padding(8.dp),
            shape = MaterialTheme.shapes.large
        ) {
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { ctx ->
                        GeckoView(ctx).apply {
                            setSession(session)
                            session.open(runtime)

                            session.navigationDelegate = object : GeckoSession.NavigationDelegate {
                                override fun onNewSession(s: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
                                    val popup = GeckoSession()
                                    if (isKuaikan) {
                                        popup.settings.userAgentMode = org.mozilla.geckoview.GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                                        popup.settings.viewportMode = org.mozilla.geckoview.GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                                    }
                                    popup.settings.userAgentOverride = activeUserAgent
                                    popup.contentDelegate = object : GeckoSession.ContentDelegate {
                                        override fun onCloseRequest(geckoSession: GeckoSession) {
                                            try { geckoSession.close() } catch (_: Exception) {}
                                            if (popupSessionState == geckoSession) {
                                                popupSessionState = null
                                            }
                                        }
                                    }
                                    popup.navigationDelegate = object : GeckoSession.NavigationDelegate {
                                        override fun onLoadRequest(popupSession: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
                                            val reqUri = request.uri
                                            if (reqUri.startsWith("http://") || reqUri.startsWith("https://")) {
                                                return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                                            }
                                            return try {
                                                val intent = android.content.Intent.parseUri(reqUri, android.content.Intent.URI_INTENT_SCHEME)
                                                if (intent.resolveActivity(context.packageManager) != null) {
                                                    context.startActivity(intent)
                                                } else {
                                                    val fallbackUrl = intent.getStringExtra("browser_fallback_url")
                                                    if (!fallbackUrl.isNullOrEmpty()) {
                                                        popupSession.loadUri(fallbackUrl)
                                                    }
                                                }
                                                GeckoResult.fromValue(AllowOrDeny.DENY)
                                            } catch (_: Exception) {
                                                GeckoResult.fromValue(AllowOrDeny.DENY)
                                            }
                                        }
                                    }
                                    popupSessionState = popup
                                    return GeckoResult.fromValue(popup)
                                }

                                override fun onLoadRequest(s: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny>? {
                                    val reqUrl = request.uri
                                    if (reqUrl.startsWith("astralstitch://progress")) {
                                        val uri = android.net.Uri.parse(reqUrl)
                                        loadedCount = uri.getQueryParameter("loaded")?.toIntOrNull() ?: 0
                                        totalCount = uri.getQueryParameter("total")?.toIntOrNull() ?: 0
                                        isScrapeReady = uri.getQueryParameter("ready")?.toBooleanStrictOrNull() ?: true
                                        return GeckoResult.fromValue(AllowOrDeny.DENY)
                                    } else if (reqUrl.startsWith("astralstitch://result")) {
                                        s.loadUri("javascript:location.href='astralstitch://data?title=' + encodeURIComponent(window._scrapedTitle||'') + '&cookie=' + encodeURIComponent(window._scrapedCookie||'') + '&images=' + encodeURIComponent(JSON.stringify(window._scrapedImages||[]));")
                                        return GeckoResult.fromValue(AllowOrDeny.DENY)
                                    } else if (reqUrl.startsWith("astralstitch://data")) {
                                        val uri = android.net.Uri.parse(reqUrl)
                                        val title = uri.getQueryParameter("title") ?: "Scraped Content"
                                        val jsCookie = uri.getQueryParameter("cookie") ?: ""
                                        val imagesJson = uri.getQueryParameter("images") ?: "[]"
                                        val list = mutableListOf<String>()
                                        try {
                                            val arr = org.json.JSONArray(imagesJson)
                                            for (i in 0 until arr.length()) {
                                                list.add(arr.getString(i))
                                            }
                                        } catch (_: Exception) {}

                                        val cm = CookieManager.getInstance()
                                        cm.flush()
                                        val cm4 = cm.getCookie(url) ?: ""

                                        val cookieMap = mutableMapOf<String, String>()
                                        fun parseIntoMap(cStr: String) {
                                            if (cStr.isBlank()) return
                                            for (p in cStr.split(";")) {
                                                val trimmed = p.trim()
                                                if (trimmed.contains("=")) {
                                                    val k = trimmed.substringBefore("=").trim()
                                                    val v = trimmed.substringAfter("=").trim()
                                                    if (k.isNotBlank()) cookieMap[k] = v
                                                } else if (trimmed.isNotBlank()) {
                                                    cookieMap[trimmed] = ""
                                                }
                                            }
                                        }

                                        parseIntoMap(cm4)
                                        if (isTappytoon) {
                                            parseIntoMap(cm.getCookie("https://www.tappytoon.com/") ?: "")
                                            parseIntoMap(cm.getCookie("https://api-global.tappytoon.com/") ?: "")
                                            parseIntoMap(cm.getCookie("https://content-repository-cdn.tappytoon.com/") ?: "")
                                        }
                                        parseIntoMap(jsCookie)

                                        val bridgeCookie = com.astral.stitchapp.rawloader.GeckoCookieBridge.getCookieString()
                                        parseIntoMap(bridgeCookie)
                                        for ((k, v) in com.astral.stitchapp.rawloader.GeckoCookieBridge.getCookies()) {
                                            if (v.isNotBlank() || !cookieMap.containsKey(k)) {
                                                cookieMap[k] = v
                                            }
                                        }

                                        try {
                                            val geckoCookies = com.astral.stitchapp.rawloader.GeckoCookieExtractor.extractCookies(context, url)
                                            for ((k, v) in geckoCookies) {
                                                if (v.isNotBlank() || !cookieMap.containsKey(k)) {
                                                    cookieMap[k] = v
                                                }
                                            }
                                        } catch (e: Exception) {
                                            android.util.Log.e("ScraperUi", "Error extracting Gecko cookies: ${e.message}", e)
                                        }

                                        val finalCookieString = cookieMap.entries.joinToString("; ") { (k, v) ->
                                            if (v.isBlank()) k else "$k=$v"
                                        }

                                        if (!hasScraped && (list.isNotEmpty() || isKuaikan)) {
                                            hasScraped = true
                                            onScrapeSuccess(title, list, finalCookieString)
                                        }
                                        return GeckoResult.fromValue(AllowOrDeny.DENY)
                                    }
                                    return GeckoResult.fromValue(AllowOrDeny.ALLOW)
                                }
                            }

                            session.contentDelegate = object : GeckoSession.ContentDelegate {
                                override fun onExternalResponse(s: GeckoSession, response: org.mozilla.geckoview.WebResponse) {
                                    if (isComix) {
                                        com.astral.stitchapp.rawloader.ComixExtensionManager.handleExternalBlobResponse(
                                            context = context,
                                            response = response,
                                            onStatusUpdate = { msg -> status = msg },
                                            onArchiveSaved = { _, queuedCount ->
                                                if (queuedCount > 0) {
                                                    onQueueUpdated()
                                                }
                                            }
                                        )
                                    }
                                }
                            }

                            session.progressDelegate = object : GeckoSession.ProgressDelegate {
                                override fun onPageStart(s: GeckoSession, pageUrl: String) {
                                    status = "Loading page..."
                                }

                                override fun onPageStop(s: GeckoSession, success: Boolean) {
                                    if (isComix) {
                                        val ver = com.astral.stitchapp.rawloader.ComixExtensionManager.getInstalledVersion(context)
                                        status = if (success) "Comix Addon active (v$ver) — Ready" else "Failed to load"
                                    } else {
                                        status = if (success) "Page loaded" else "Failed to load"
                                        s.loadUri(buildJsUri(false))
                                    }
                                }
                            }

                            if (!isComix) {
                                if (isKuaikan) {
                                    session.settings.userAgentMode = org.mozilla.geckoview.GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                                    session.settings.viewportMode = org.mozilla.geckoview.GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                                }
                                session.settings.userAgentOverride = activeUserAgent
                                if (!isTappytoon) {
                                    session.loadUri(if (url.contains("kakao", ignoreCase = true)) fixKakaoUrl(url) else url)
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize().padding(bottom = 120.dp)
                )

                popupSessionState?.let { popup ->
                    Dialog(onDismissRequest = {
                        try { popup.close() } catch (_: Exception) {}
                        popupSessionState = null
                    }) {
                        Card(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                            AndroidView(
                                factory = { ctx ->
                                    GeckoView(ctx).apply {
                                        setSession(popup)
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                    tonalElevation = 4.dp,
                    shadowElevation = 6.dp
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (totalCount > 0 || !isScrapeReady) {
                            if (!isScrapeReady && totalCount > 0) {
                                ModernProgressBar(
                                    progress = loadedCount.toFloat() / totalCount.toFloat(),
                                    label = "Loading images ($loadedCount/$totalCount)",
                                    height = 7.dp
                                )
                            } else if (!isScrapeReady) {
                                ModernProgressBar(
                                    progress = null,
                                    label = "Detecting viewer images...",
                                    showPercent = false,
                                    height = 7.dp
                                )
                            } else if (totalCount > 0) {
                                Text(
                                    text = "✓ All $totalCount images loaded — ready to scrape",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color(0xFF22C55E),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = onDismiss,
                                modifier = Modifier.weight(0.85f).height(40.dp),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = "Close",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            FilledTonalButton(
                                onClick = {
                                    status = "Reloading page..."
                                    session.reload()
                                },
                                modifier = Modifier.weight(0.9f).height(40.dp),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = "Reload",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Button(
                                onClick = {
                                    status = if (isKuaikan) "Generating cookie..." else "Scraping started..."
                                    session.loadUri(buildJsUri(true))
                                },
                                enabled = isScrapeReady,
                                modifier = Modifier.weight(if (isKuaikan) 1.4f else 1.15f).height(40.dp),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = if (isKuaikan) "Generate Cookie" else "Scrape",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StandardWebViewScraperDialog(
    url: String,
    script: String,
    onDismiss: () -> Unit,
    onScrapeSuccess: (String, List<String>, String) -> Unit
) {
    val currentContext = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var status by remember { mutableStateOf("Loading page...") }
    var activeScript by remember(script) { mutableStateOf(script) }

    val isMrBlue = url.contains("mrblue") || script.contains("MrBlue") || script.contains("mrblue")
    val isMangaGo = url.contains("mangago", ignoreCase = true) || script.contains("MangaGo", ignoreCase = true)
    val isKagane = url.contains("kagane", ignoreCase = true) || script.contains("Kagane", ignoreCase = true)
    var loadedCount by remember { mutableIntStateOf(0) }
    var totalCount by remember { mutableIntStateOf(0) }
    var isScrapeReady by remember { mutableStateOf(true) }
    var hasScraped by remember { mutableStateOf(false) }

    LaunchedEffect(isMangaGo, isKagane) {
        if (isMangaGo && com.astral.stitchapp.rawloader.MangaGoSyncManager.isAutoSyncEnabled(currentContext)) {
            com.astral.stitchapp.rawloader.MangaGoSyncManager.checkAndSyncScript(currentContext, forceManual = false)
            activeScript = com.astral.stitchapp.rawloader.MangaGoSyncManager.getScraperScript(currentContext)
        }
        if (isKagane) {
            com.astral.stitchapp.rawloader.KaganeSyncManager.setLastBaseUrl(currentContext, url)
            if (com.astral.stitchapp.rawloader.KaganeSyncManager.isAutoSyncEnabled(currentContext)) {
                com.astral.stitchapp.rawloader.KaganeSyncManager.checkAndSyncScript(currentContext, forceManual = false)
                activeScript = com.astral.stitchapp.rawloader.KaganeSyncManager.getScraperScript(currentContext)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Card(
            modifier = Modifier.fillMaxSize().padding(8.dp),
            shape = MaterialTheme.shapes.large
        ) {
            Box(Modifier.fillMaxSize()) {
                AndroidView(
                    factory = { context ->
                        WebView(context).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.databaseEnabled = true
                            settings.setSupportMultipleWindows(true)
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                            settings.userAgentString = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 Mobile Safari/537.36"

                            val cookieManager = CookieManager.getInstance()
                            cookieManager.setAcceptCookie(true)
                            cookieManager.setAcceptThirdPartyCookies(this, true)
                            if (isMangaGo) {
                                val cfg = com.astral.stitchapp.rawloader.MangaGoSyncManager.getConfig(context)
                                cookieManager.setCookie("https://www.mangago.me", "${cfg.superCookieName}=${cfg.superCookieValue}; path=/")
                                cookieManager.setCookie(url, "${cfg.superCookieName}=${cfg.superCookieValue}; path=/")
                            }

                            addJavascriptInterface(ScraperJsInterface(
                                context = context,
                                onResult = { t, i, jsCookie ->
                                    if (!hasScraped) {
                                        hasScraped = true
                                        val cm = CookieManager.getInstance()
                                        val currentCookie = cm.getCookie(url) ?: ""
                                        val merged = com.astral.stitchapp.rawloader.GeckoCookieExtractor.mergeCookieStrings(currentCookie, jsCookie)
                                        onScrapeSuccess(t, i, if (merged.isNotBlank()) merged else currentCookie)
                                    }
                                },
                                onLog = { msg -> status = msg },
                                onProgress = { loaded, total, ready ->
                                    loadedCount = loaded
                                    totalCount = total
                                    isScrapeReady = ready
                                }
                            ), "Android")

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                                    val reqUrl = request?.url?.toString() ?: return false
                                    if (reqUrl.startsWith("http://") || reqUrl.startsWith("https://")) {
                                        return false
                                    }
                                    return try {
                                        val intent = android.content.Intent.parseUri(reqUrl, android.content.Intent.URI_INTENT_SCHEME)
                                        val ctx = view?.context ?: return true
                                        if (intent.resolveActivity(ctx.packageManager) != null) {
                                            ctx.startActivity(intent)
                                        } else {
                                            val fallbackUrl = intent.getStringExtra("browser_fallback_url")
                                            if (!fallbackUrl.isNullOrEmpty()) {
                                                view?.loadUrl(fallbackUrl)
                                            }
                                        }
                                        true
                                    } catch (e: Exception) {
                                        true
                                    }
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                    super.onPageStarted(view, url, favicon)
                                    view?.evaluateJavascript(activeScript, null)
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    view?.evaluateJavascript("""
                                        Object.defineProperty(navigator, 'webdriver', { get: () => undefined });
                                    """.trimIndent(), null)
                                    view?.evaluateJavascript(activeScript, null)
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                    Log.d("ScraperJS", consoleMessage?.message() ?: "")
                                    return true
                                }

                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: android.os.Message?
                                ): Boolean {
                                    val parentWebView = view ?: return false
                                    val newWebView = WebView(parentWebView.context).apply {
                                        settings.javaScriptEnabled = true
                                        settings.domStorageEnabled = true
                                        settings.databaseEnabled = true
                                        settings.setSupportMultipleWindows(true)
                                        settings.javaScriptCanOpenWindowsAutomatically = true
                                        settings.useWideViewPort = true
                                        settings.loadWithOverviewMode = true
                                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                                        settings.userAgentString = parentWebView.settings.userAgentString

                                        val cm = CookieManager.getInstance()
                                        cm.setAcceptCookie(true)
                                        cm.setAcceptThirdPartyCookies(this, true)

                                        webViewClient = object : WebViewClient() {
                                            override fun shouldOverrideUrlLoading(v: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                                                val popupUrl = request?.url?.toString() ?: return false
                                                if (popupUrl.startsWith("http://") || popupUrl.startsWith("https://")) {
                                                    return false
                                                }
                                                return try {
                                                    val intent = android.content.Intent.parseUri(popupUrl, android.content.Intent.URI_INTENT_SCHEME)
                                                    val ctx = v?.context ?: return true
                                                    if (intent.resolveActivity(ctx.packageManager) != null) {
                                                        ctx.startActivity(intent)
                                                    } else {
                                                        val fallbackUrl = intent.getStringExtra("browser_fallback_url")
                                                        if (!fallbackUrl.isNullOrEmpty()) {
                                                            parentWebView.loadUrl(fallbackUrl)
                                                        }
                                                    }
                                                    true
                                                } catch (e: Exception) {
                                                    true
                                                }
                                            }
                                        }
                                    }

                                    val transport = resultMsg?.obj as? WebView.WebViewTransport
                                    if (transport != null) {
                                        transport.webView = newWebView
                                        resultMsg.sendToTarget()
                                    }
                                    return true
                                }
                            }
                            loadUrl(url)
                            webView = this
                        }
                    },
                    modifier = Modifier.fillMaxSize().padding(bottom = 120.dp)
                )

                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
                    tonalElevation = 4.dp,
                    shadowElevation = 6.dp
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isMrBlue || totalCount > 0 || !isScrapeReady) {
                            if (!isScrapeReady && totalCount > 0) {
                                ModernProgressBar(
                                    progress = loadedCount.toFloat() / totalCount.toFloat(),
                                    label = "Loading images ($loadedCount/$totalCount)",
                                    height = 7.dp
                                )
                            } else if (!isScrapeReady) {
                                ModernProgressBar(
                                    progress = null,
                                    label = "Detecting viewer images...",
                                    showPercent = false,
                                    height = 7.dp
                                )
                            } else if (totalCount > 0) {
                                Text(
                                    text = "✓ All $totalCount images loaded — ready to scrape",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color(0xFF22C55E),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = onDismiss,
                                modifier = Modifier.weight(0.85f).height(40.dp),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = "Close",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            FilledTonalButton(
                                onClick = {
                                    status = "Reloading page..."
                                    webView?.reload()
                                },
                                modifier = Modifier.weight(0.9f).height(40.dp),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = "Reload",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Button(
                                onClick = {
                                    status = "Scraping started..."
                                    webView?.evaluateJavascript(activeScript) {
                                        webView?.evaluateJavascript("window.runScraper();", null)
                                    }
                                },
                                enabled = isScrapeReady,
                                modifier = Modifier.weight(1.15f).height(40.dp),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = "Scrape",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

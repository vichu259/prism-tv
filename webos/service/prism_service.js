"use strict";

const http = require("http");
const https = require("https");
const zlib = require("zlib");
const { URL } = require("url");
const Service = require("webos-service");

const service = new Service("tv.prism.app.service");

function fetchWithRedirects(targetUrl, headers, timeoutMs, redirectsLeft, cb, method, reqBody) {
  let parsed;
  try {
    parsed = new URL(targetUrl);
  } catch (e) {
    return cb(new Error("Invalid URL: " + targetUrl));
  }

  const lib = parsed.protocol === "https:" ? https : http;
  const reqHeaders = Object.assign({ "Accept-Encoding": "gzip, deflate" }, headers || {});
  const httpMethod = method || "GET";
  if (reqBody && !reqHeaders["Content-Length"]) {
    reqHeaders["Content-Length"] = Buffer.byteLength(reqBody, "utf8");
  }

  const req = lib.request(
    {
      protocol: parsed.protocol,
      hostname: parsed.hostname,
      port: parsed.port || (parsed.protocol === "https:" ? 443 : 80),
      path: parsed.pathname + parsed.search,
      method: httpMethod,
      headers: reqHeaders,
      timeout: timeoutMs || 25000,
    },
    (res) => {
      const code = res.statusCode || 0;
      if ([301, 302, 303, 307, 308].includes(code) && res.headers.location && redirectsLeft > 0) {
        res.resume();
        let nextUrl;
        try {
          nextUrl = new URL(res.headers.location, targetUrl).toString();
        } catch (e) {
          return cb(new Error("Bad redirect URL"));
        }
        // Preserve Cookie/UA/Referer; strip Authorization only if host changes (caller locks finalUrl on handshake).
        const nextHeaders = Object.assign({}, headers || {});
        try {
          if (new URL(nextUrl).host !== parsed.host) delete nextHeaders.Authorization;
        } catch (_) {}
        return fetchWithRedirects(nextUrl, nextHeaders, timeoutMs, redirectsLeft - 1, cb);
      }

      let stream = res;
      const enc = (res.headers["content-encoding"] || "").toLowerCase();
      if (enc === "gzip") stream = res.pipe(zlib.createGunzip());
      else if (enc === "deflate") stream = res.pipe(zlib.createInflate());

      const chunks = [];
      let total = 0;
      const MAX_BYTES = 16 * 1024 * 1024;
      stream.on("data", (chunk) => {
        total += chunk.length;
        if (total <= MAX_BYTES) chunks.push(chunk);
      });
      stream.on("end", () => {
        const body = Buffer.concat(chunks).toString("utf8");
        const cleanFinal = parsed.origin + parsed.pathname;
        cb(null, { status: code, finalUrl: cleanFinal, fullUrl: targetUrl, body });
      });
      stream.on("error", (err) => cb(err));
    }
  );

  req.on("timeout", () => {
    req.destroy(new Error("Request timed out"));
  });
  req.on("error", (err) => cb(err));
  if (reqBody) req.write(reqBody);
  req.end();
}

service.register("ping", (message) => {
  message.respond({ returnValue: true, version: "0.4.1" });
});

service.register("http", (message) => {
  const payload = message.payload || {};
  if (!payload.url) {
    message.respond({ returnValue: false, errorText: "Missing url" });
    return;
  }
  fetchWithRedirects(
    payload.url,
    payload.headers || {},
    payload.timeoutMs || 25000,
    5,
    (err, res) => {
      if (err) {
        message.respond({ returnValue: false, errorText: err.message || String(err) });
        return;
      }
      message.respond({
        returnValue: true,
        status: res.status,
        finalUrl: res.finalUrl,
        fullUrl: res.fullUrl,
        body: res.body,
      });
    },
    payload.method || "GET",
    payload.body || null
  );
});

// Local stream proxy on 127.0.0.1 so webOS <video> can play streams requiring custom MAG User-Agent headers.
let proxyServer = null;
let proxyPort = 0;

function ensureProxy(cb) {
  if (proxyServer && proxyPort > 0) return cb(null, proxyPort);
  proxyServer = http.createServer((clientReq, clientRes) => {
    let parsedReq;
    try {
      parsedReq = new URL(clientReq.url, "http://127.0.0.1");
    } catch (_) {
      clientRes.writeHead(400);
      clientRes.end();
      return;
    }
    const target = parsedReq.searchParams.get("u");
    const ua = parsedReq.searchParams.get("ua") || "";
    if (!target) {
      clientRes.writeHead(400);
      clientRes.end("Missing u");
      return;
    }
    pipeUpstream(target, ua, clientReq, clientRes, 4);
  });
  proxyServer.listen(0, "127.0.0.1", () => {
    proxyPort = proxyServer.address().port;
    cb(null, proxyPort);
  });
  proxyServer.on("error", (err) => cb(err));
}

function pipeUpstream(targetUrl, ua, clientReq, clientRes, redirectsLeft) {
  let u;
  try {
    u = new URL(targetUrl);
  } catch (_) {
    clientRes.writeHead(400);
    clientRes.end();
    return;
  }
  const lib = u.protocol === "https:" ? https : http;
  const headers = {};
  if (ua) headers["User-Agent"] = ua;
  if (clientReq.headers.range) headers["Range"] = clientReq.headers.range;

  const up = lib.request(
    {
      protocol: u.protocol,
      hostname: u.hostname,
      port: u.port || (u.protocol === "https:" ? 443 : 80),
      path: u.pathname + u.search,
      method: "GET",
      headers,
      timeout: 25000,
    },
    (upRes) => {
      const code = upRes.statusCode || 200;
      if ([301, 302, 303, 307, 308].includes(code) && upRes.headers.location && redirectsLeft > 0) {
        upRes.resume();
        const next = new URL(upRes.headers.location, targetUrl).toString();
        return pipeUpstream(next, ua, clientReq, clientRes, redirectsLeft - 1);
      }

      const ct = (upRes.headers["content-type"] || "").toLowerCase();
      const isM3u8 = ct.includes("mpegurl") || u.pathname.toLowerCase().endsWith(".m3u8");
      if (isM3u8 && code >= 200 && code < 300) {
        const chunks = [];
        upRes.on("data", (c) => chunks.push(c));
        upRes.on("end", () => {
          const text = Buffer.concat(chunks).toString("utf8");
          const rewritten = text
            .split("\n")
            .map((line) => {
              const trimmed = line.trim();
              if (!trimmed || trimmed.startsWith("#")) return line;
              try {
                const abs = new URL(trimmed, targetUrl).toString();
                return (
                  "http://127.0.0.1:" +
                  proxyPort +
                  "/stream?u=" +
                  encodeURIComponent(abs) +
                  (ua ? "&ua=" + encodeURIComponent(ua) : "")
                );
              } catch (_) {
                return line;
              }
            })
            .join("\n");
          clientRes.writeHead(200, {
            "Content-Type": "application/vnd.apple.mpegurl",
            "Access-Control-Allow-Origin": "*",
          });
          clientRes.end(rewritten);
        });
        return;
      }

      const outHeaders = { "Access-Control-Allow-Origin": "*" };
      ["content-type", "content-length", "content-range", "accept-ranges"].forEach((h) => {
        if (upRes.headers[h]) outHeaders[h] = upRes.headers[h];
      });
      clientRes.writeHead(code, outHeaders);
      upRes.pipe(clientRes);
    }
  );
  up.on("error", () => {
    if (!clientRes.headersSent) clientRes.writeHead(502);
    clientRes.end();
  });
  clientReq.on("close", () => up.destroy());
  up.end();
}

service.register("proxyStart", (message) => {
  ensureProxy((err, port) => {
    if (err) message.respond({ returnValue: false, errorText: err.message });
    else message.respond({ returnValue: true, port });
  });
});

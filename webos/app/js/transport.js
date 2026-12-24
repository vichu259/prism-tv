(function () {
  "use strict";

  let proxyPort = 0;

  function hasLuna() {
    return typeof window.webOS !== "undefined" && window.webOS.service && typeof window.webOS.service.request === "function";
  }

  function lunaCall(method, params) {
    return new Promise((resolve, reject) => {
      window.webOS.service.request("luna://tv.prism.app.service", {
        method,
        parameters: params || {},
        onSuccess(res) {
          resolve(res);
        },
        onFailure(err) {
          reject(new Error((err && (err.errorText || err.message)) || "Luna service error"));
        },
      });
    });
  }

  class RateLimitedError extends Error {
    constructor() {
      super("The portal is limiting requests right now. Wait a few minutes, then press Try again.");
      this.isRateLimited = true;
    }
  }

  const PrismTransport = {
    RateLimitedError,

    async getWithFinalUrl(url, headers, timeoutMs) {
      if (hasLuna()) {
        const res = await lunaCall("http", { url, headers: headers || {}, timeoutMs: timeoutMs || 25000 });
        if (!res.returnValue) throw new Error(res.errorText || "HTTP request failed");
        if (res.status === 429) throw new RateLimitedError();
        if (res.status < 200 || res.status >= 300) {
          let host = url;
          try { host = new URL(url).host; } catch (_) {}
          throw new Error("HTTP " + res.status + " from " + host);
        }
        return { body: res.body || "", finalUrl: res.finalUrl || url };
      }

      // Desktop browser fallback (for local UI preview outside LG TV)
      const resp = await fetch(url, { method: "GET" });
      if (resp.status === 429) throw new RateLimitedError();
      if (!resp.ok) throw new Error("HTTP " + resp.status);
      const body = await resp.text();
      const finalUrl = (resp.url || url).split("?")[0];
      return { body, finalUrl };
    },

    async get(url, headers, timeoutMs) {
      const r = await this.getWithFinalUrl(url, headers, timeoutMs);
      return r.body;
    },

    async postJson(url, payload, headers, timeoutMs) {
      const bodyStr = JSON.stringify(payload);
      const reqHeaders = Object.assign({ "Content-Type": "application/json", Accept: "application/json" }, headers || {});
      if (hasLuna()) {
        const res = await lunaCall("http", {
          url,
          method: "POST",
          headers: reqHeaders,
          body: bodyStr,
          timeoutMs: timeoutMs || 15000,
        });
        if (!res.returnValue) throw new Error(res.errorText || "HTTP POST failed");
        if (res.status < 200 || res.status >= 300) throw new Error("HTTP " + res.status);
        return res.body || "";
      }
      const resp = await fetch(url, { method: "POST", headers: reqHeaders, body: bodyStr });
      if (!resp.ok) throw new Error("HTTP " + resp.status);
      return await resp.text();
    },

    async proxyStreamUrl(url, userAgent) {
      if (!hasLuna() || !userAgent) return url;
      try {
        if (!proxyPort) {
          const r = await lunaCall("proxyStart", {});
          if (r && r.port) proxyPort = r.port;
        }
        if (proxyPort) {
          return (
            "http://127.0.0.1:" +
            proxyPort +
            "/stream?u=" +
            encodeURIComponent(url) +
            "&ua=" +
            encodeURIComponent(userAgent)
          );
        }
      } catch (_) {}
      return url;
    },
  };

  window.PrismTransport = PrismTransport;
})();

(function () {
  "use strict";

  const BACK_CODES = new Set([461, 8, 27]); // LG webOS Back=461, Backspace=8, Escape=27
  let okDownAt = 0;
  let okLongFired = false;
  let okTimer = null;
  let swallowNextOkUp = false;
  let backHandler = null;
  let mediaHandler = null;

  function visibleFocusables(root) {
    const scope = root || document;
    return Array.from(scope.querySelectorAll(".focusable, input.search-input, input.text-field")).filter((el) => {
      if (el.disabled || el.offsetParent === null) return false;
      const r = el.getBoundingClientRect();
      return r.width > 0 && r.height > 0;
    });
  }

  function activeScope() {
    const modal = document.getElementById("modal-root");
    if (modal && !modal.classList.contains("hidden")) return modal;
    const player = document.getElementById("player-root");
    if (player && !player.classList.contains("hidden")) return player;
    return document.getElementById("app");
  }

  function moveFocus(dir) {
    const scope = activeScope();
    const list = visibleFocusables(scope);
    if (!list.length) return;
    const cur = document.activeElement;
    if (!cur || !scope.contains(cur)) {
      list[0].focus();
      return;
    }
    const cr = cur.getBoundingClientRect();
    const cx = cr.left + cr.width / 2;
    const cy = cr.top + cr.height / 2;

    let best = null;
    let bestScore = Infinity;

    for (const el of list) {
      if (el === cur) continue;
      const r = el.getBoundingClientRect();
      const x = r.left + r.width / 2;
      const y = r.top + r.height / 2;
      const dx = x - cx;
      const dy = y - cy;

      if (dir === "left" && dx >= -4) continue;
      if (dir === "right" && dx <= 4) continue;
      if (dir === "up" && dy >= -4) continue;
      if (dir === "down" && dy <= 4) continue;

      const primary = dir === "left" || dir === "right" ? Math.abs(dx) : Math.abs(dy);
      const secondary = dir === "left" || dir === "right" ? Math.abs(dy) : Math.abs(dx);
      const score = primary + secondary * 2.8;
      if (score < bestScore) {
        bestScore = score;
        best = el;
      }
    }

    if (best) {
      best.focus({ preventScroll: false });
      try { best.scrollIntoView({ block: "nearest", inline: "nearest" }); } catch (_) {}
    }
  }

  document.addEventListener("keydown", (e) => {
    const code = e.keyCode || e.which;
    const tag = document.activeElement && document.activeElement.tagName;
    const isInput = tag === "INPUT" || tag === "TEXTAREA";

    if (BACK_CODES.has(code)) {
      if (isInput && code === 8) return; // allow Backspace inside text inputs
      e.preventDefault();
      if (backHandler) backHandler();
      return;
    }

    // Media & Channel keys on LG Magic Remote
    if ([415, 19, 413, 412, 417, 427, 428, 33, 34].includes(code)) {
      if (mediaHandler && mediaHandler(code)) {
        e.preventDefault();
        return;
      }
    }

    if (code === 37) { if (isInput) return; e.preventDefault(); moveFocus("left"); return; }
    if (code === 39) { if (isInput) return; e.preventDefault(); moveFocus("right"); return; }
    if (code === 38) { e.preventDefault(); moveFocus("up"); return; }
    if (code === 40) { e.preventDefault(); moveFocus("down"); return; }

    if (code === 13 && !isInput) {
      if (e.repeat) {
        e.preventDefault();
        return;
      }
      e.preventDefault();
      okDownAt = Date.now();
      okLongFired = false;
      const target = document.activeElement;
      clearTimeout(okTimer);
      okTimer = setTimeout(() => {
        if (target && typeof target._onLongClick === "function") {
          okLongFired = true;
          swallowNextOkUp = true;
          target._onLongClick();
        }
      }, 520);
    }
  });

  document.addEventListener("keyup", (e) => {
    const code = e.keyCode || e.which;
    const tag = document.activeElement && document.activeElement.tagName;
    if (code === 13 && tag !== "INPUT" && tag !== "TEXTAREA") {
      clearTimeout(okTimer);
      if (swallowNextOkUp || okLongFired) {
        swallowNextOkUp = false;
        okLongFired = false;
        e.preventDefault();
        return;
      }
      if (okDownAt > 0) {
        okDownAt = 0;
        const target = document.activeElement;
        if (target && typeof target.click === "function") target.click();
      }
    }
  });

  window.PrismSpatial = {
    setBackHandler(fn) { backHandler = fn; },
    setMediaHandler(fn) { mediaHandler = fn; },
    focusFirst(root) {
      const list = visibleFocusables(root || activeScope());
      if (list[0]) list[0].focus();
    },
    bindLongClick(el, fn) {
      el._onLongClick = fn;
      el.addEventListener("contextmenu", (ev) => {
        ev.preventDefault();
        fn();
      });
    },
  };
})();

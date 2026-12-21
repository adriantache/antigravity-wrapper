package com.adriantache.antigravitywrapper.bridge

/**
 * Document-start JavaScript injected into Antigravity frames (including the cross-origin
 * https://antigravity.static.usercontent.goog iframe) via AndroidX WebViewCompat.
 *
 * Responsibilities:
 * 1. Polyfill web Notifications inside the iframe and forward them over _AntigravityBridge.
 * 2. Observe the live composer DOM (Lexical editor, model selector, permissions, send/stop, voice).
 * 3. Apply CSS enhancements (enlarged send button, optional hidden voice button, tablet scrolling,
 *    or offscreen hiding of the web composer card when the native Compose composer is active).
 * 4. Prevent web focus-loss layout shifts when tapping the model/permissions selector while typing.
 * 5. Execute native composer actions (Lexical paste+send, stop, model/permission scrape & select,
 *    file attach, voice trigger, Escape dispatch).
 * 6. Report inner SPA scroll state so native Pull-to-Refresh does not hijack chat scrolling.
 */
object AntigravityBridgeScript {

    const val BRIDGE_NAME = "_AntigravityBridge"

    val SCRIPT: String = """
(function() {
  if (window.__agyWrapperBridgeInstalled) return;
  window.__agyWrapperBridgeInstalled = true;

  var BRIDGE_NAME = '_AntigravityBridge';
  var config = {
    nativeComposerEnabled: true,
    showVoiceButton: false,
    isTablet: false,
    isDesktopMode: false,
    enhancedWebComposer: true,
    composerSpacerPx: 0
  };
  var lastStateJson = '';
  var lastReportedHasComposer = false;
  var lastCssText = '';
  var lastCanScrollUp = null;
  var stateTimer = null;
  var navTimers = [];
  var lastKnownHref = window.location.href;
  var lastUserNavAt = 0;
  var sawNarrowCollapsibleSidebar = false;
  var isSending = false;
  var isScrapingOverlay = false;
  var isSyncingDraft = false;
  var suppressNativeFocusUntil = 0;
  var lastReportedWebDraft = null;
  var lastReportedWebDraftKey = '';
  var draftReportTimer = null;
  var knownSlashCommands = {};
  var pendingAttachBatches = {};

  function markUserNavigation() {
    lastUserNavAt = Date.now();
  }

  function beginOverlayScrape() {
    isScrapingOverlay = true;
  }

  function endOverlayScrape() {
    isScrapingOverlay = false;
    suppressNativeFocusUntil = Date.now() + 600;
  }

  function postToNative(payload) {
    try {
      var bridge = window[BRIDGE_NAME];
      if (bridge && typeof bridge.postMessage === 'function') {
        bridge.postMessage(JSON.stringify(payload));
        return true;
      }
    } catch (e) {}
    return false;
  }

  function sleep(ms) {
    return new Promise(function(resolve) { setTimeout(resolve, ms); });
  }

  // 1. Notification polyfill (works inside cross-origin iframes too)
  (function installNotificationPolyfill() {
    function emitNotification(title, options) {
      options = options || {};
      var targetUrl = '';
      if (options.data) {
        if (typeof options.data === 'string') targetUrl = options.data;
        else if (options.data.url) targetUrl = options.data.url;
        else if (options.data.link) targetUrl = options.data.link;
      }
      if (!targetUrl) targetUrl = window.location.href;
      var sent = postToNative({
        type: 'notification',
        title: title || 'Antigravity',
        body: options.body || '',
        url: targetUrl
      });
      if (!sent && window._AntigravityNotifier && window._AntigravityNotifier.postNotification) {
        window._AntigravityNotifier.postNotification(title || 'Antigravity', options.body || '', targetUrl);
      }
    }

    if (!window.Notification || !window.Notification._isAntigravityBridge) {
      function AntigravityNotification(title, options) {
        emitNotification(title, options);
        this.title = title;
        this.body = (options && options.body) || '';
        this.data = options && options.data;
        this.close = function() {};
      }
      AntigravityNotification.permission = 'granted';
      AntigravityNotification._isAntigravityBridge = true;
      AntigravityNotification.requestPermission = function(cb) {
        if (cb) cb('granted');
        return Promise.resolve('granted');
      };
      try { window.Notification = AntigravityNotification; } catch (e) {}
    }

    if (window.ServiceWorkerRegistration && window.ServiceWorkerRegistration.prototype) {
      window.ServiceWorkerRegistration.prototype.showNotification = function(title, options) {
        emitNotification(title, options);
        return Promise.resolve();
      };
    }
  })();

  // 2. DOM finders based on verified antigravity.static.usercontent.goog structure
  function findAllComposerRoots() {
    var list = Array.prototype.slice.call(document.querySelectorAll('[data-testid="agent-input-box"]'));
    var byId = document.getElementById('antigravity.agentSidePanelInputBox');
    if (byId) {
      var covered = list.some(function(r) { return r === byId || r.contains(byId); });
      if (!covered) list.push(byId);
    }
    return list;
  }

  function findPaneBranchForRoot(root, otherRoots) {
    var cur = root;
    var candidate = null;
    while (cur && cur.parentElement && cur.parentElement !== document.body && cur.parentElement !== document.documentElement) {
      var parent = cur.parentElement;
      var sharesWithOther = false;
      for (var i = 0; i < otherRoots.length; i++) {
        if (otherRoots[i] !== root && parent.contains(otherRoots[i])) {
          sharesWithOther = true;
          break;
        }
      }
      if (sharesWithOther) {
        return cur;
      }
      var r = cur.getBoundingClientRect();
      if (r.width >= 100 && r.height >= 120) {
        candidate = cur;
      }
      cur = parent;
    }
    return candidate || cur;
  }

  function isRootObscuredByAnotherRootPane(root, visibleRoots) {
    if (visibleRoots.length <= 1) return false;
    var branch = findPaneBranchForRoot(root, visibleRoots);
    if (!branch) return false;
    var r = branch.getBoundingClientRect();
    if (r.width < 40 || r.height < 40) return false;
    var cx = Math.max(1, Math.min(window.innerWidth - 1, r.left + r.width * 0.5));
    var cy = Math.max(1, Math.min(window.innerHeight - 1, Math.max(40, r.top + Math.min(r.height * 0.45, 220))));
    var topEl = document.elementFromPoint(cx, cy);
    if (!topEl) return false;
    if (branch.contains(topEl) || topEl.contains(branch)) return false;
    for (var i = 0; i < visibleRoots.length; i++) {
      var other = visibleRoots[i];
      if (other === root) continue;
      var otherBranch = findPaneBranchForRoot(other, visibleRoots);
      if (otherBranch && (otherBranch.contains(topEl) || topEl.contains(otherBranch))) {
        return true;
      }
    }
    return false;
  }

  function findComposerRoot() {
    var roots = findAllComposerRoots();
    if (roots.length === 0) return null;
    if (roots.length === 1) return roots[0];
    var visible = [];
    for (var i = 0; i < roots.length; i++) {
      if (isRootActuallyVisible(roots[i])) visible.push(roots[i]);
    }
    if (visible.length === 0) return roots[roots.length - 1];
    if (visible.length === 1) return visible[0];
    for (var j = visible.length - 1; j >= 0; j--) {
      if (!isRootObscuredByAnotherRootPane(visible[j], visible)) {
        return visible[j];
      }
    }
    return visible[visible.length - 1];
  }

  function findComposerCard() {
    var root = findComposerRoot();
    if (!root) return null;
    return root.querySelector('.surface-composer-card') || root;
  }

  function findEditor() {
    var root = findComposerRoot() || document;
    return root.querySelector('[data-lexical-editor="true"][contenteditable="true"]') ||
      root.querySelector('[aria-label="Message input"][contenteditable="true"]') ||
      root.querySelector('[role="combobox"][contenteditable="true"]');
  }

  function findSendButton() {
    var root = findComposerRoot() || document;
    return root.querySelector('[data-testid="send-button"]') ||
      root.querySelector('.agy-send-button') ||
      root.querySelector('button[aria-label="Send message"]');
  }

  function findStopButton() {
    var root = findComposerRoot() || document;
    var sendBtn = findSendButton();
    if (sendBtn) {
      var label = (sendBtn.getAttribute('aria-label') || sendBtn.getAttribute('title') || '').toLowerCase();
      if (label.indexOf('stop') !== -1 || label.indexOf('cancel') !== -1 || label.indexOf('interrupt') !== -1) {
        return sendBtn;
      }
    }
    return root.querySelector('button[aria-label*="Stop" i], button[aria-label*="Cancel" i], [data-testid*="stop" i], [data-testid*="cancel" i]');
  }

  function findVoiceButton() {
    var root = findComposerRoot() || document;
    return root.querySelector('button[aria-label="Record voice memo"]') ||
      root.querySelector('button[data-tooltip-id="input-send-button-record-tooltip"]');
  }

  function findModelTrigger() {
    var root = findComposerRoot() || document;
    return root.querySelector('[data-testid="model-selector-trigger"]') ||
      root.querySelector('button[aria-label^="Select model"]');
  }

  function findPermissionsTrigger() {
    var root = findComposerRoot() || document;
    return root.querySelector('[data-testid="permissions-selector-trigger"]') ||
      root.querySelector('button[aria-label*="permissions preset" i]');
  }

  function findFileInput() {
    var root = findComposerRoot() || document;
    return root.querySelector('input[type="file"]');
  }

  function extractTriggerLabel(el, prefixRegex) {
    if (!el) return '';
    // Use textContent instead of innerText to avoid forcing synchronous Blink layout reflows
    var txt = (el.textContent || '').trim().replace(/\s+/g, ' ');
    if (txt) return txt;
    var aria = el.getAttribute('aria-label') || '';
    var match = aria.match(/current:\s*(.+)$/i);
    if (match && match[1]) return match[1].trim();
    return aria.replace(prefixRegex, '').trim();
  }

  function triggerElementClick(el) {
    if (!el) return;
    var rect = el.getBoundingClientRect();
    var opts = {
      bubbles: true,
      cancelable: true,
      view: window,
      clientX: rect.left + rect.width / 2,
      clientY: rect.top + rect.height / 2
    };
    try { el.dispatchEvent(new PointerEvent('pointerdown', opts)); } catch (e) {}
    try { el.dispatchEvent(new MouseEvent('mousedown', opts)); } catch (e) {}
    try { el.dispatchEvent(new PointerEvent('pointerup', opts)); } catch (e) {}
    try { el.dispatchEvent(new MouseEvent('mouseup', opts)); } catch (e) {}
    try { el.click(); } catch (e) {}
  }

  // 3. Dynamic CSS injection
  function ensureStyles() {
    var head = document.head || document.documentElement;
    if (!head) return;
    var style = document.getElementById('agy-wrapper-styles');
    if (!style) {
      style = document.createElement('style');
      style.id = 'agy-wrapper-styles';
      head.appendChild(style);
    }

    var css = [];

    // Hide voice button unless user explicitly enabled it in Settings
    if (!config.showVoiceButton) {
      css.push(
        'button[aria-label="Record voice memo"],' +
        'button[data-tooltip-id="input-send-button-record-tooltip"] {' +
        '  display: none !important;' +
        '}'
      );
    } else {
      css.push(
        'button[aria-label="Record voice memo"],' +
        'button[data-tooltip-id="input-send-button-record-tooltip"] {' +
        '  margin-right: 12px !important;' +
        '}'
      );
    }

    // Enhanced web composer styling (used when native bar is off or toggled to web composer)
    if (config.enhancedWebComposer) {
      css.push(
        'body:not(.agy-native-composer-active) [data-testid="send-button"],' +
        'body:not(.agy-native-composer-active) .agy-send-button {' +
        '  width: 40px !important;' +
        '  height: 40px !important;' +
        '  min-width: 40px !important;' +
        '  min-height: 40px !important;' +
        '  padding: 8px !important;' +
        '  margin-left: 8px !important;' +
        '}' +
        'body:not(.agy-native-composer-active) [data-testid="send-button"] svg,' +
        'body:not(.agy-native-composer-active) .agy-send-button svg {' +
        '  width: 20px !important;' +
        '  height: 20px !important;' +
        '}' +
        'body:not(.agy-native-composer-active) [data-testid="model-selector-trigger"],' +
        'body:not(.agy-native-composer-active) [data-testid="permissions-selector-trigger"] {' +
        '  min-height: 36px !important;' +
        '  padding-left: 10px !important;' +
        '  padding-right: 10px !important;' +
        '}'
      );
    }

    var spacerPx = Math.max(0, Math.round(Number(config.composerSpacerPx) || 0));

    // Offscreen-hide the web composer card while Native Composer is active
    // (kept mounted & non-display:none so Lexical paste + Base UI menus stay actionable;
    // anchored at x=0 with clip-path + CSS containment to avoid inflating compositor bounds or reflowing chat)
    css.push(
      'body.agy-native-composer-active [data-testid="agent-input-box"] .surface-composer-card,' +
      'body.agy-native-composer-active [id="antigravity.agentSidePanelInputBox"] .surface-composer-card {' +
      '  position: fixed !important;' +
      '  left: 0 !important;' +
      '  bottom: 0 !important;' +
      '  width: 320px !important;' +
      '  max-width: 100vw !important;' +
      '  height: 1px !important;' +
      '  max-height: 1px !important;' +
      '  opacity: 0 !important;' +
      '  pointer-events: none !important;' +
      '  z-index: -1 !important;' +
      '  clip-path: inset(100%) !important;' +
      '  contain: layout paint style !important;' +
      '  overflow: hidden !important;' +
      '}' +
      'body.agy-native-composer-active [data-testid="agent-input-box"] {' +
      '  padding-bottom: ' + (spacerPx > 0 ? spacerPx : 4) + 'px !important;' +
      '}' +
      'body.agy-native-composer-active [data-agy-empty-composer-parent="true"] {' +
      (spacerPx === 0 ? '  height: 0 !important;' : '') +
      '  min-height: 0 !important;' +
      '  padding-top: 0 !important;' +
      '  padding-bottom: 0 !important;' +
      '  margin-top: 0 !important;' +
      '  margin-bottom: 0 !important;' +
      '  border: 0 !important;' +
      '  outline: none !important;' +
      '  box-shadow: none !important;' +
      '  background: transparent !important;' +
      '  overflow: visible !important;' +
      '}' +
      'body.agy-native-composer-active [data-testid="agent-input-box"][data-agy-empty-composer-shell="true"],' +
      'body.agy-native-composer-active [data-agy-empty-composer-shell="true"] {' +
      '  height: ' + spacerPx + 'px !important;' +
      '  min-height: ' + spacerPx + 'px !important;' +
      '  padding: 0 !important;' +
      '  margin: 0 !important;' +
      '  border: 0 !important;' +
      '  outline: none !important;' +
      '  box-shadow: none !important;' +
      '  background: transparent !important;' +
      '  pointer-events: none !important;' +
      '  overflow: visible !important;' +
      '}' +
      'body.agy-native-composer-active [data-agy-empty-shell-inner="true"],' +
      'body.agy-native-composer-active [data-agy-empty-composer-shell="true"] .surface-composer,' +
      'body.agy-native-composer-active [data-agy-empty-composer-shell="true"] [id="antigravity.agentSidePanelInputBox"] {' +
      '  height: 0 !important;' +
      '  min-height: 0 !important;' +
      '  padding: 0 !important;' +
      '  margin: 0 !important;' +
      '  border: 0 !important;' +
      '  outline: none !important;' +
      '  box-shadow: none !important;' +
      '  background: transparent !important;' +
      '  pointer-events: none !important;' +
      '  overflow: visible !important;' +
      '}'
    );

    // Hide menu/dialog/drawer/typeahead popover invisibly during programmatic scraping
    css.push(
      'body.agy-scraping-menu [role="menu"],' +
      'body.agy-scraping-menu [role="listbox"],' +
      'body.agy-scraping-menu [role="dialog"],' +
      'body.agy-scraping-menu [aria-modal="true"],' +
      'body.agy-scraping-menu .agy-overlay,' +
      'body.agy-scraping-menu [id*="typeahead"],' +
      'body.agy-scraping-menu [class*="typeahead"],' +
      'body.agy-scraping-menu [data-testid*="typeahead"],' +
      'body.agy-scraping-menu [data-testid*="slash"],' +
      'body.agy-scraping-menu [data-agy-scraped-portal="true"] {' +
      '  opacity: 0 !important;' +
      '  pointer-events: none !important;' +
      '  transition: none !important;' +
      '  animation: none !important;' +
      '}' +
      'body.agy-native-composer-active.agy-scraping-slash [data-testid="agent-input-box"] .surface-composer-card,' +
      'body.agy-native-composer-active.agy-scraping-slash [id="antigravity.agentSidePanelInputBox"] .surface-composer-card {' +
      '  height: auto !important;' +
      '  max-height: 120px !important;' +
      '  clip-path: none !important;' +
      '  contain: none !important;' +
      '  overflow: visible !important;' +
      '}'
    );

    // Prevent root-level horizontal page drift in mobile/tablet mode without breaking
    // position:sticky or inner horizontally-scrollable code/diff blocks
    if (!config.isDesktopMode) {
      css.push(
        'html, body {' +
        '  overflow-x: clip !important;' +
        '  max-width: 100% !important;' +
        '}'
      );
    }

    // Tablet scroll unlock while keyboard is open
    if (config.isTablet) {
      css.push(
        '[class*="overflow-y-auto"], [class*="overflow-auto"] {' +
        '  -webkit-overflow-scrolling: touch !important;' +
        '  touch-action: pan-y !important;' +
        '  overscroll-behavior-y: contain !important;' +
        '}'
      );
    }

    var cssText = css.join('\n');
    if (cssText !== lastCssText || style.textContent !== cssText) {
      lastCssText = cssText;
      style.textContent = cssText;
    }
    syncBodyClasses();
  }

  function isRootActuallyVisible(root) {
    if (!root || !document.contains(root)) return false;
    var editor = root.querySelector('[data-lexical-editor="true"][contenteditable="true"]') ||
      root.querySelector('[aria-label="Message input"][contenteditable="true"]') ||
      root.querySelector('[role="combobox"][contenteditable="true"]');
    if (!editor) return false;

    var el = root;
    while (el && el !== document.documentElement) {
      if (el.hidden || el.getAttribute('aria-hidden') === 'true') return false;
      var cs = window.getComputedStyle(el);
      if (cs.display === 'none' || cs.visibility === 'hidden' || parseFloat(cs.opacity) === 0) {
        return false;
      }
      el = el.parentElement;
    }

    var hostEl = root;
    var rootRect = hostEl.getBoundingClientRect();
    if (rootRect.width < 10 && hostEl.parentElement) {
      rootRect = hostEl.parentElement.getBoundingClientRect();
    }
    if (rootRect.width < 10 || rootRect.left >= window.innerWidth - 10 || rootRect.right <= 10) {
      return false;
    }

    // Only treat the sidebar as hiding the composer when the sidebar is actually visible on top
    // (NOT obscured underneath a full-screen conversation pane) and overlays the composer
    // both horizontally AND vertically (the mobile Projects screen stacks a quick-start composer
    // *below* the sidebar list, so sRect.bottom <= rootRect.top there).
    var sidebar = document.querySelector('[data-testid="conversation-list-sidebar"], [data-sidebar-scroll-container="true"]');
    if (sidebar && !sidebar.contains(root) && isConversationListVisible()) {
      var sRect = sidebar.getBoundingClientRect();
      var overlapsHorizontally = sRect.right > rootRect.left + (rootRect.width * 0.5) &&
        sRect.left < rootRect.right - (rootRect.width * 0.5);
      var overlapsVertically = sRect.bottom > rootRect.top + 24;
      if (overlapsHorizontally && overlapsVertically) {
        return false;
      }
    }

    return true;
  }

  function isComposerActuallyVisible() {
    return isRootActuallyVisible(findComposerRoot());
  }

  function elementHasVisibleContent(el, excludedNode) {
    if (!el || el === excludedNode) return false;
    var tag = (el.tagName || '').toLowerCase();
    if (tag === 'script' || tag === 'style' || tag === 'template') return false;
    if (tag === 'input' && (el.type === 'file' || el.type === 'hidden')) return false;
    if (el.hidden || el.getAttribute('aria-hidden') === 'true') return false;

    var cs = window.getComputedStyle(el);
    if (cs.display === 'none' || cs.visibility === 'hidden' || parseFloat(cs.opacity) === 0) {
      return false;
    }
    // Ignore visually hidden screen-reader-only helpers (e.g. Tailwind sr-only)
    if (cs.position === 'absolute' && cs.overflow === 'hidden' &&
        parseFloat(cs.width) <= 2 && parseFloat(cs.height) <= 2) {
      return false;
    }

    if (!excludedNode || !el.contains(excludedNode)) {
      if (tag === 'button' || tag === 'a' || tag === 'img' || tag === 'svg' ||
          tag === 'select' || tag === 'textarea' ||
          (tag === 'input' && el.type !== 'file' && el.type !== 'hidden') ||
          el.getAttribute('role') === 'button') {
        return true;
      }
    }

    var nodes = el.childNodes;
    for (var i = 0; i < nodes.length; i++) {
      var node = nodes[i];
      if (node.nodeType === 3) {
        if ((node.nodeValue || '').trim().length > 0) return true;
      } else if (node.nodeType === 1) {
        if (elementHasVisibleContent(node, excludedNode)) return true;
      }
    }
    return false;
  }

  function setClass(el, className, active) {
    if (!el || !el.classList) return;
    var has = el.classList.contains(className);
    if (active && !has) {
      el.classList.add(className);
    } else if (!active && has) {
      el.classList.remove(className);
    }
  }

  function syncBoolAttr(prevNodes, nextNodes, attrName) {
    var nextSet = new Set(nextNodes);
    for (var i = 0; i < prevNodes.length; i++) {
      var prev = prevNodes[i];
      if (!nextSet.has(prev)) {
        prev.removeAttribute(attrName);
      }
    }
    for (var j = 0; j < nextNodes.length; j++) {
      var next = nextNodes[j];
      if (next && next.getAttribute(attrName) !== 'true') {
        next.setAttribute(attrName, 'true');
      }
    }
  }

  function hasSingleVisibleChild(parent) {
    if (!parent) return false;
    var children = parent.children;
    var count = 0;
    for (var i = 0; i < children.length; i++) {
      var child = children[i];
      var tag = (child.tagName || '').toLowerCase();
      if (tag === 'script' || tag === 'style' || tag === 'template') continue;
      if (child.hidden || child.getAttribute('aria-hidden') === 'true') continue;
      var cs = window.getComputedStyle(child);
      if (cs.display !== 'none' && cs.visibility !== 'hidden' && parseFloat(cs.opacity) !== 0) {
        count++;
        if (count > 1) return false;
      }
    }
    return count === 1;
  }

  function syncBodyClasses(cachedHasComposer) {
    var body = document.body;
    if (!body) return false;
    var allRoots = findAllComposerRoots();
    var root = findComposerRoot();

    var hasComposer = typeof cachedHasComposer === 'boolean' ? cachedHasComposer : isRootActuallyVisible(root);
    var isNativeActive = config.nativeComposerEnabled && hasComposer;

    // Pure READ phase first (avoid read-after-write forced synchronous style/layout recalculation).
    // Uses React-immune data-agy-* attributes so React className updates never strip collapse rules.
    var nextEmptyShells = [];
    var nextEmptyInners = [];
    var nextEmptyParents = [];
    if (isNativeActive) {
      for (var k = 0; k < allRoots.length; k++) {
        var r = allRoots[k];
        var card = r.querySelector('.surface-composer-card');
        if (!card) continue;

        // Collapse every empty wrapper between card and root (regardless of class/nesting depth)
        var cur = card.parentElement;
        while (cur && cur !== r && r.contains(cur)) {
          if (!elementHasVisibleContent(cur, card)) {
            nextEmptyInners.push(cur);
            var curKids = cur.children;
            for (var ck = 0; ck < curKids.length; ck++) {
              var kid = curKids[ck];
              if (kid !== card && !kid.contains(card)) {
                nextEmptyInners.push(kid);
              }
            }
          } else {
            break;
          }
          cur = cur.parentElement;
        }

        // Collapse root itself and single-child sticky footer parents when root has no extra visible UI
        var rootHasExtra = elementHasVisibleContent(r, card);
        if (!rootHasExtra) {
          nextEmptyShells.push(r);
          var rootKids = r.children;
          for (var rk = 0; rk < rootKids.length; rk++) {
            var rKid = rootKids[rk];
            if (rKid !== card && !rKid.contains(card)) {
              nextEmptyInners.push(rKid);
            }
          }

          var p = r.parentElement;
          for (var depth = 0; depth < 4 && p && p !== document.body && p !== document.documentElement; depth++) {
            if (hasSingleVisibleChild(p)) {
              nextEmptyParents.push(p);
              p = p.parentElement;
            } else {
              break;
            }
          }
        }
      }
    }

    var prevShells = document.querySelectorAll('[data-agy-empty-composer-shell="true"]');
    var prevInners = document.querySelectorAll('[data-agy-empty-shell-inner="true"]');
    var prevParents = document.querySelectorAll('[data-agy-empty-composer-parent="true"]');

    // Pure WRITE phase
    setClass(body, 'agy-native-composer-active', isNativeActive);
    syncBoolAttr(prevShells, nextEmptyShells, 'data-agy-empty-composer-shell');
    syncBoolAttr(prevInners, nextEmptyInners, 'data-agy-empty-shell-inner');
    syncBoolAttr(prevParents, nextEmptyParents, 'data-agy-empty-composer-parent');
    if (root) {
      attachComposerObserver(root);
      if (isNativeActive && document.activeElement) {
        handOffHiddenLexicalFocus(document.activeElement);
      }
    }
    setClass(body, 'agy-tablet-scroll', !!config.isTablet);
    return hasComposer;
  }

  // 4. Focus guards:
  //    a) Prevent web Lexical blur from blocking model/permissions taps in web composer mode
  //    b) Hand off auto-focus on the hidden Lexical editor (e.g. on "+ New Conversation") to native TextField
  var lastNativeFocusRequestAt = 0;
  function handOffHiddenLexicalFocus(target) {
    if (!config.nativeComposerEnabled || isSending || isSyncingDraft) return;
    if (!target || typeof target.closest !== 'function') return;
    var editor = target.closest('[data-lexical-editor="true"]');
    if (!editor) return;
    if (!isComposerActuallyVisible()) return;
    try { editor.blur(); } catch (e) {}
    if (isScrapingOverlay || Date.now() < suppressNativeFocusUntil) return;
    var now = Date.now();
    if (now - lastNativeFocusRequestAt > 150) {
      lastNativeFocusRequestAt = now;
      postToNative({ type: 'requestNativeFocus' });
    }
  }

  function installFocusGuard() {
    document.addEventListener('mousedown', function(e) {
      var target = e.target;
      if (!target || typeof target.closest !== 'function') return;
      var trigger = target.closest('[data-testid="model-selector-trigger"], [data-testid="permissions-selector-trigger"]');
      if (!trigger) return;
      var active = document.activeElement;
      if (active && active.getAttribute && active.getAttribute('data-lexical-editor') === 'true') {
        // Keep focus steady during press so layout does not jump before click fires
        e.preventDefault();
      }
    }, true);

    document.addEventListener('focusin', function(e) {
      handOffHiddenLexicalFocus(e.target);
    }, true);
  }

  // 5. State observation
  var observedComposerRoot = null;
  var composerObserver = null;

  function attachComposerObserver(root) {
    if (!root || root === observedComposerRoot) return;
    if (composerObserver) {
      try { composerObserver.disconnect(); } catch (e) {}
    }
    observedComposerRoot = root;
    composerObserver = new MutationObserver(function() {
      scheduleStateReport();
      if (!config.nativeComposerEnabled && !isSyncingDraft) {
        var ed = findEditor();
        if (ed && (document.activeElement === ed || (lastReportedWebDraft && lastReportedWebDraft.length > 0))) {
          scheduleWebDraftReport();
        }
      }
    });
    composerObserver.observe(root, {
      childList: true,
      subtree: true,
      attributes: true,
      attributeFilter: ['disabled', 'aria-label', 'aria-expanded', 'aria-disabled', 'hidden', 'aria-hidden']
    });
  }

  var UUID_PATTERN = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/i;
  var CONV_ID_PROP_PATTERN = /^(conversation|cascade|trajectory|thread|chat)(Id|_id|ID)$/;
  var CONV_OBJ_PROP_PATTERN = /^(conversation|cascade|trajectory|thread|chat)$/;
  var GENERIC_TITLE_PATTERN = /^(antigravity(\s+remote)?|new\s+(conversation|chat)|untitled(\s+conversation|\s+chat)?|conversations?|projects?|inbox|chats?|loading\.{0,3}|connecting\.{0,3}|reconnecting\.{0,3}|agent|remote\s+control)$/i;
  var STANDALONE_TITLE_NOISE_PATTERN = /^(just\s+now|now|yesterday|today|\d{1,2}:\d{2}(?:\s*[ap]m)?|\d+\s*(?:s|sec|secs|second|seconds|m|min|mins|minute|minutes|h|hr|hrs|hour|hours|d|day|days|w|wk|wks|week|weeks|mo|month|months|y|yr|yrs|year|years)(?:\s+ago)?|(?:working|running|thinking|generating|waiting(?:\s+for\s+\w+)?|idle|active|online|offline|connected|connecting|reconnecting)\.{0,3}|back|close|menu|sidebar|new|share|more|settings?|usage|\d+)$/i;

  function sanitizeConversationIdValue(val) {
    if (typeof val === 'number' && isFinite(val)) return String(val);
    if (typeof val !== 'string') return '';
    var s = val.trim();
    if (!s || s.length > 128) return '';
    if (/^(new|null|undefined|none|default|root|app|sidebar|main|list|home)$/i.test(s)) return '';
    var uuid = s.match(UUID_PATTERN);
    if (uuid) return uuid[0].toLowerCase();
    if (/^[a-zA-Z0-9][a-zA-Z0-9._:-]{3,96}$/.test(s)) return s;
    return '';
  }

  function getReactFiber(el) {
    if (!el || typeof el !== 'object') return null;
    try {
      var keys = Object.keys(el);
      for (var i = 0; i < keys.length; i++) {
        var k = keys[i];
        if (k.indexOf('__reactFiber$') === 0 || k.indexOf('__reactInternalInstance$') === 0) {
          return el[k];
        }
      }
    } catch (e) {}
    return null;
  }

  function extractConversationIdFromProps(props) {
    if (!props || typeof props !== 'object') return '';
    try {
      var keys = Object.keys(props);
      for (var i = 0; i < keys.length; i++) {
        var k = keys[i];
        if (CONV_ID_PROP_PATTERN.test(k)) {
          var direct = sanitizeConversationIdValue(props[k]);
          if (direct) return direct;
        }
      }
      for (var j = 0; j < keys.length; j++) {
        var ok = keys[j];
        if (CONV_OBJ_PROP_PATTERN.test(ok)) {
          var obj = props[ok];
          if (obj && typeof obj === 'object') {
            var nested = sanitizeConversationIdValue(
              obj.id || obj.cascadeId || obj.trajectoryId || obj.conversationId || obj.threadId || obj.chatId || obj.uuid
            );
            if (nested) return nested;
          }
        }
      }
    } catch (e) {}
    return '';
  }

  function extractConversationIdFromFiber(startEl, stopContainingEl, maxDepth, allowNonUuidKey) {
    var cur = getReactFiber(startEl);
    for (var depth = 0; cur && depth < maxDepth; depth++, cur = cur.return) {
      try {
        var sn = cur.stateNode;
        if (stopContainingEl && sn && sn.nodeType === 1 && (sn === stopContainingEl || sn.contains(stopContainingEl))) {
          break;
        }
        var fromProps = extractConversationIdFromProps(cur.memoizedProps);
        if (fromProps) return fromProps;

        if (typeof cur.key === 'string' && cur.key.length > 0) {
          var keyUuid = cur.key.match(UUID_PATTERN);
          if (keyUuid) return keyUuid[0].toLowerCase();
          if (allowNonUuidKey && !/^\d+$/.test(cur.key)) {
            var cleanKey = sanitizeConversationIdValue(cur.key);
            if (cleanKey && cleanKey.length >= 6) return cleanKey;
          }
        }
      } catch (e) {}
    }
    return '';
  }

  function extractConversationIdFromDomAncestors(root, stopContainingEl) {
    var attrNames = [
      'data-conversation-id',
      'data-cascade-id',
      'data-trajectory-id',
      'data-thread-id',
      'data-chat-id'
    ];
    var cur = root;
    for (var depth = 0; cur && cur !== document.body && cur !== document.documentElement && depth < 25; depth++, cur = cur.parentElement) {
      if (stopContainingEl && cur.contains(stopContainingEl)) break;
      for (var i = 0; i < attrNames.length; i++) {
        var v = sanitizeConversationIdValue(cur.getAttribute(attrNames[i]));
        if (v) return v;
      }
    }
    return '';
  }

  function extractConversationIdFromUrl() {
    try {
      var params = new URLSearchParams(window.location.search || '');
      var paramNames = ['conversationId', 'cascadeId', 'trajectoryId', 'threadId', 'chatId', 'conversation_id', 'cascade_id'];
      for (var i = 0; i < paramNames.length; i++) {
        var val = sanitizeConversationIdValue(params.get(paramNames[i]));
        if (val) return val;
      }
    } catch (e) {}
    var urlPart = (window.location.pathname || '') + (window.location.search || '') + (window.location.hash || '');
    var uuidMatch = urlPart.match(UUID_PATTERN);
    return uuidMatch ? uuidMatch[0].toLowerCase() : '';
  }

  function normalizeConversationTitle(raw) {
    if (!raw || typeof raw !== 'string') return '';
    var txt = raw
      .replace(/[\u200B-\u200D\uFEFF]/g, '')
      .replace(/\s+/g, ' ')
      .trim();
    if (!txt) return '';

    // Strip trailing relative timestamps or live status suffixes without touching mid-sentence words
    txt = txt
      .replace(/(?:\s+[·•|—–-]\s+|\s+)(?:just\s+now|yesterday|today|\d{1,2}:\d{2}(?:\s*[ap]m)?|\d+\s*(?:s|sec|secs|m|min|mins|h|hr|hrs|d|day|days|w|wk|wks|mo|yr|yrs)(?:\s+ago)?)$/i, '')
      .replace(/\s+[·•|—–-]\s+(?:working|running|thinking|generating|waiting(?:\s+for\s+\w+)?|loading|connecting|reconnecting)\.{0,3}$/i, '')
      .replace(/^[\s·•|—–-]+|[\s·•|—–-]+$/g, '')
      .replace(/\s+/g, ' ')
      .trim();

    if (!txt || txt.length < 2 || GENERIC_TITLE_PATTERN.test(txt) || STANDALONE_TITLE_NOISE_PATTERN.test(txt)) {
      return '';
    }
    return txt.slice(0, 80);
  }

  function extractCleanTitleFromElement(container) {
    if (!container) return '';
    var candidates = [];
    var titleEl = container.querySelector('[data-testid*="title" i], h1, h2, h3, [class*="truncate"]');
    if (titleEl) candidates.push(titleEl);

    var leaves = container.querySelectorAll('span, div, p, a, h1, h2, h3, h4');
    for (var i = 0; i < leaves.length; i++) {
      var el = leaves[i];
      if (el.children.length > 0) continue;
      var btnAnc = el.closest('button, [role="button"]');
      if (btnAnc && btnAnc !== container && container.contains(btnAnc) && !el.closest('[data-testid*="title" i]')) {
        continue;
      }
      candidates.push(el);
    }

    for (var j = 0; j < candidates.length; j++) {
      var raw = (candidates[j].textContent || '').trim();
      if (!raw) continue;
      var parts = raw.split(/\n|\s+[·•|]\s+/);
      for (var p = 0; p < parts.length; p++) {
        var seg = parts[p].replace(/\s+/g, ' ').trim();
        if (!seg || STANDALONE_TITLE_NOISE_PATTERN.test(seg)) continue;
        var cleaned = normalizeConversationTitle(seg);
        if (cleaned) return cleaned;
      }
    }

    var fallbackRaw = (container.textContent || '').trim();
    if (fallbackRaw) {
      var fParts = fallbackRaw.split(/\n|\s+[·•|]\s+/);
      for (var fp = 0; fp < fParts.length; fp++) {
        var fSeg = fParts[fp].replace(/\s+/g, ' ').trim();
        if (!fSeg || STANDALONE_TITLE_NOISE_PATTERN.test(fSeg)) continue;
        var fCleaned = normalizeConversationTitle(fSeg);
        if (fCleaned) return fCleaned;
      }
    }
    return '';
  }

  function findConversationHeaderContainer(root, sidebar) {
    if (!root) return null;
    var rootRect = root.getBoundingClientRect();
    if (rootRect.width < 10 && root.parentElement) {
      rootRect = root.parentElement.getBoundingClientRect();
    }

    var anc = root.parentElement;
    for (var depth = 0; anc && anc !== document.documentElement && depth < 18; depth++, anc = anc.parentElement) {
      var headers = anc.querySelectorAll('header, [role="banner"], [data-testid*="conversation-header" i]');
      for (var i = 0; i < headers.length; i++) {
        var h = headers[i];
        if (root.contains(h) || (sidebar && sidebar.contains(h))) continue;
        if (!isElementVisible(h)) continue;
        var hRect = h.getBoundingClientRect();
        if (hRect.height < 16 || hRect.height > 128 || hRect.top < -8 || hRect.top > 128) continue;
        if (rootRect.width >= 10 && (hRect.right <= rootRect.left + 20 || hRect.left >= rootRect.right - 20)) {
          continue;
        }
        return h;
      }
    }

    if (!isConversationListVisible()) {
      var backBtn = findConversationBackButton();
      if (backBtn) {
        var row = backBtn.parentElement;
        for (var rDepth = 0; row && row !== document.body && rDepth < 4; rDepth++, row = row.parentElement) {
          if (root.contains(row) || (sidebar && sidebar.contains(row))) break;
          var rRect = row.getBoundingClientRect();
          if (rRect.top >= -8 && rRect.top <= 116 && rRect.height >= 24 && rRect.height <= 116 && rRect.width >= 140) {
            var rowTitle = extractCleanTitleFromElement(row);
            if (rowTitle) return row;
          }
        }
      }
    }

    return null;
  }

  function computeConversationIdentity(hasComposer) {
    if (!hasComposer) {
      return { conversationKey: '', fallbackConversationKey: '' };
    }

    var root = findComposerRoot();
    var sidebar = document.querySelector('[data-testid="conversation-list-sidebar"], [data-sidebar-scroll-container="true"]');

    // 1. Mobile full-width Projects / Conversations list quick-start composer
    // Must check isConversationListVisible() because mobile keeps sidebar mounted underneath open conversations!
    if (sidebar && isConversationListVisible()) {
      var sRect = sidebar.getBoundingClientRect();
      if (sRect.width >= window.innerWidth * 0.7 && sRect.right > 20 && sRect.left < window.innerWidth - 20) {
        return { conversationKey: 'projects_list', fallbackConversationKey: '' };
      }
    }

    // 2. New Conversation screen (shows project selector inside composer)
    var projectTrigger = root ? root.querySelector('[data-testid="project-selector-trigger"]') : null;
    if (projectTrigger) {
      var projName = extractTriggerLabel(projectTrigger, /^Select project,?\s*/i) || 'default';
      return { conversationKey: 'new:' + projName, fallbackConversationKey: '' };
    }

    // 3. Extract stable conversation ID (URL -> DOM data-* -> React Fiber on composer -> active sidebar item)
    var primaryId = extractConversationIdFromUrl();
    if (!primaryId && root) {
      primaryId = extractConversationIdFromDomAncestors(root, sidebar);
    }
    if (!primaryId && root) {
      primaryId = extractConversationIdFromFiber(root, sidebar, 45, false);
    }

    var activeItem = sidebar
      ? sidebar.querySelector('[aria-current="page"], [aria-selected="true"], [data-active="true"], [data-selected="true"]')
      : null;

    if (!primaryId && activeItem) {
      primaryId = sanitizeConversationIdValue(
        activeItem.getAttribute('data-conversation-id') ||
        activeItem.getAttribute('data-cascade-id') ||
        activeItem.getAttribute('data-trajectory-id') ||
        activeItem.getAttribute('data-id')
      );
      if (!primaryId) {
        var href = activeItem.getAttribute('href') || '';
        var hrefUuid = href.match(UUID_PATTERN);
        if (hrefUuid) {
          primaryId = hrefUuid[0].toLowerCase();
        } else if (href && href.length > 1 && href !== '#') {
          primaryId = sanitizeConversationIdValue(href.replace(/^[#/]+/, '').replace(/\//g, '_'));
        }
      }
      if (!primaryId) {
        primaryId = extractConversationIdFromFiber(activeItem, sidebar, 8, true);
      }
    }

    // 4. Extract clean normalized conversation title (never reads chat message markdown h1/h2!)
    var headerContainer = findConversationHeaderContainer(root, sidebar);
    var cleanTitle = extractCleanTitleFromElement(headerContainer);
    if (!cleanTitle && activeItem) {
      cleanTitle = extractCleanTitleFromElement(activeItem);
    }
    if (!cleanTitle) {
      cleanTitle = normalizeConversationTitle((document.title || '').trim());
    }
    var titleKey = cleanTitle ? ('conv:' + cleanTitle.toLowerCase()) : '';

    if (primaryId) {
      return {
        conversationKey: 'id:' + primaryId.toLowerCase(),
        fallbackConversationKey: titleKey
      };
    }
    if (titleKey) {
      return {
        conversationKey: titleKey,
        fallbackConversationKey: ''
      };
    }

    var urlPart = (window.location.pathname || '') + (window.location.search || '') + (window.location.hash || '');
    return {
      conversationKey: 'url:' + urlPart,
      fallbackConversationKey: ''
    };
  }

  function computeConversationKey(hasComposer) {
    return computeConversationIdentity(hasComposer).conversationKey;
  }

  function computeComposerState(cachedHasComposer) {
    var hasComposer = typeof cachedHasComposer === 'boolean' ? cachedHasComposer : isComposerActuallyVisible();
    var identity = computeConversationIdentity(hasComposer);
    var isUserNav = (Date.now() - lastUserNavAt) < 4000;
    var modelTrigger = findModelTrigger();
    var permTrigger = findPermissionsTrigger();
    var stopBtn = findStopButton();
    var voiceBtn = findVoiceButton();
    var fileInput = findFileInput();

    var leftFrac = 0;
    var rightFrac = 1;
    var root = findComposerRoot();
    if (hasComposer && root && window.innerWidth > 0) {
      var hostEl = root;
      var r = hostEl.getBoundingClientRect();
      if (r.width < 10 && hostEl.parentElement) {
        r = hostEl.parentElement.getBoundingClientRect();
      }
      if (r.width >= 10) {
        var clampedLeft = Math.max(0, Math.min(window.innerWidth, r.left));
        var clampedRight = Math.max(clampedLeft, Math.min(window.innerWidth, r.right));
        leftFrac = Math.round((clampedLeft / window.innerWidth) * 1000) / 1000;
        rightFrac = Math.round((clampedRight / window.innerWidth) * 1000) / 1000;
      }
    }

    return {
      type: 'composerState',
      hasComposer: hasComposer,
      conversationKey: identity.conversationKey,
      fallbackConversationKey: identity.fallbackConversationKey,
      isUserNavigation: isUserNav,
      currentModel: extractTriggerLabel(modelTrigger, /^Select model,?\s*/i),
      currentPermissions: extractTriggerLabel(permTrigger, /^Agent permissions preset selector,?\s*/i),
      isGenerating: !!stopBtn,
      hasVoiceButton: !!voiceBtn,
      hasAttach: !!fileInput,
      composerLeftFraction: leftFrac,
      composerRightFraction: rightFrac
    };
  }

  function reportComposerState(force) {
    lastKnownHref = window.location.href;
    var hasComposer = syncBodyClasses();
    lastReportedHasComposer = hasComposer;
    var state = computeComposerState(hasComposer);
    var json = JSON.stringify(state);
    if (force || json !== lastStateJson) {
      lastStateJson = json;
      postToNative(state);
    }
  }

  function scheduleStateReport() {
    if (stateTimer) clearTimeout(stateTimer);
    stateTimer = setTimeout(function() {
      stateTimer = null;
      reportComposerState(false);
    }, 120);
  }

  function scheduleNavigationCheck() {
    for (var i = 0; i < navTimers.length; i++) {
      clearTimeout(navTimers[i]);
    }
    navTimers = [
      setTimeout(function() { reportComposerState(false); }, 120),
      setTimeout(function() { reportComposerState(false); }, 600),
      setTimeout(function() { reportComposerState(false); }, 1500)
    ];
  }

  // 6. Inner SPA scroll tracking for native Pull-to-Refresh
  function findScrollableAncestor(startEl) {
    var el = startEl;
    while (el && el !== document.documentElement) {
      if (el.nodeType === 1) {
        var cs = window.getComputedStyle(el);
        if (/(auto|scroll|overlay)/.test(cs.overflowY) && el.scrollHeight > el.clientHeight + 4) {
          return el;
        }
      }
      el = el.parentElement;
    }
    return null;
  }

  function emitScrollState(canScrollUp) {
    if (canScrollUp !== lastCanScrollUp) {
      lastCanScrollUp = canScrollUp;
      postToNative({ type: 'scrollState', canScrollUp: canScrollUp });
    }
  }

  function resetHorizontalDrift() {
    if (config.isDesktopMode) return;
    if (window.visualViewport && window.visualViewport.scale > 1.02) return;
    if (window.scrollX !== 0 || (document.documentElement && document.documentElement.scrollLeft !== 0)) {
      window.scrollTo(0, window.scrollY || 0);
      if (document.documentElement) document.documentElement.scrollLeft = 0;
      if (document.body) document.body.scrollLeft = 0;
    }
  }

  function installScrollTracker() {
    var scrollRaf = 0;
    var pendingScrollTarget = null;

    document.addEventListener('touchstart', function(e) {
      resetHorizontalDrift();
      var scroller = findScrollableAncestor(e.target);
      if (scroller) {
        emitScrollState(scroller.scrollTop > 2);
      } else {
        emitScrollState(window.scrollY > 2);
      }
    }, { capture: true, passive: true });

    // Coalesce scroll events to at most 1 rAF per frame with zero getBoundingClientRect() calls
    document.addEventListener('scroll', function(e) {
      pendingScrollTarget = e.target;
      if (scrollRaf) return;
      scrollRaf = window.requestAnimationFrame(function() {
        scrollRaf = 0;
        resetHorizontalDrift();
        var target = pendingScrollTarget;
        pendingScrollTarget = null;
        if (target && target.nodeType === 1) {
          if (target.scrollHeight > target.clientHeight + 4) {
            emitScrollState(target.scrollTop > 2);
          }
        } else {
          emitScrollState(window.scrollY > 2);
        }
      });
    }, { capture: true, passive: true });

    if (window.visualViewport) {
      window.visualViewport.addEventListener('scroll', resetHorizontalDrift, { passive: true });
      window.visualViewport.addEventListener('resize', resetHorizontalDrift, { passive: true });
    }
  }

  // 7. Lexical text reading, draft sync, slash menu scraping & send
  function isSendButtonEnabled() {
    var sendBtn = findSendButton();
    return !!(sendBtn && !sendBtn.disabled && sendBtn.getAttribute('aria-disabled') !== 'true');
  }

  function readEditorText(editor) {
    if (!editor) return '';

    function extractInlineText(node, parentBlock) {
      if (!node) return '';
      if (node.nodeType === 3) return node.nodeValue || '';
      if (node.nodeType !== 1) return '';
      var tag = (node.tagName || '').toUpperCase();
      if (tag === 'BR') {
        if (parentBlock && node === parentBlock.lastChild) {
          return '';
        }
        return '\n';
      }
      var out = '';
      var children = node.childNodes;
      for (var i = 0; i < children.length; i++) {
        out += extractInlineText(children[i], parentBlock);
      }
      return out;
    }

    var raw = '';
    var blockTags = { P: true, DIV: true, LI: true, BLOCKQUOTE: true, PRE: true };
    var topChildren = editor.children;
    var hasBlockChildren = false;
    if (topChildren && topChildren.length > 0) {
      for (var c = 0; c < topChildren.length; c++) {
        if (blockTags[(topChildren[c].tagName || '').toUpperCase()]) {
          hasBlockChildren = true;
          break;
        }
      }
    }

    if (hasBlockChildren) {
      var blocks = [];
      for (var b = 0; b < topChildren.length; b++) {
        blocks.push(extractInlineText(topChildren[b], topChildren[b]));
      }
      raw = blocks.join('\n');
    } else {
      raw = editor.innerText || editor.textContent || '';
    }

    var normalized = raw
      .replace(/\r\n/g, '\n')
      .replace(/[\u200B\uFEFF]/g, '')
      .replace(/\u00A0/g, ' ');
    if (normalized.trim().length === 0) return '';
    return normalized;
  }

  function hasEditorContent(editor) {
    if (!editor) return false;
    if (readEditorText(editor).length > 0) return true;
    return !!editor.querySelector('[data-lexical-decorator="true"], [contenteditable="false"]');
  }

  function reportWebDraft(force) {
    if (!force && (config.nativeComposerEnabled || isSending || isSyncingDraft || isScrapingOverlay)) return;
    var editor = findEditor();
    var hasComposer = isComposerActuallyVisible();
    var key = computeConversationKey(hasComposer);
    if (!editor) {
      if (force) {
        postToNative({
          type: 'webDraftSnapshot',
          conversationKey: key,
          text: '',
          hasEditor: false
        });
      }
      return;
    }
    var text = readEditorText(editor);
    if (!force && key === lastReportedWebDraftKey && text === lastReportedWebDraft) return;
    lastReportedWebDraftKey = key;
    lastReportedWebDraft = text;
    postToNative({
      type: force ? 'webDraftSnapshot' : 'webDraftChanged',
      conversationKey: key,
      text: text,
      hasEditor: true
    });
  }

  function scheduleWebDraftReport() {
    if (draftReportTimer) clearTimeout(draftReportTimer);
    draftReportTimer = setTimeout(function() {
      draftReportTimer = null;
      reportWebDraft(false);
    }, 120);
  }

  function selectAllInEditor(editor) {
    editor.focus({ preventScroll: true });
    var sel = window.getSelection();
    if (sel) {
      var range = document.createRange();
      range.selectNodeContents(editor);
      sel.removeAllRanges();
      sel.addRange(range);
    }
    try { document.dispatchEvent(new Event('selectionchange')); } catch (e) {}
  }

  function collapseSelectionToEnd(editor) {
    editor.focus({ preventScroll: true });
    var sel = window.getSelection();
    if (sel) {
      var range = document.createRange();
      range.selectNodeContents(editor);
      range.collapse(false);
      sel.removeAllRanges();
      sel.addRange(range);
    }
    try { document.dispatchEvent(new Event('selectionchange')); } catch (e) {}
  }

  async function clearLexicalEditor(editor) {
    for (var attempt = 0; attempt < 3; attempt++) {
      if (!hasEditorContent(editor)) return;
      selectAllInEditor(editor);
      await sleep(20);
      try {
        editor.dispatchEvent(new InputEvent('beforeinput', {
          bubbles: true,
          cancelable: true,
          inputType: 'deleteContentBackward'
        }));
      } catch (e) {}
      if (hasEditorContent(editor)) {
        try { document.execCommand('delete', false); } catch (e) {}
      }
      await sleep(25);
    }
  }

  async function insertTextIntoEditor(editor, text, preferTyping) {
    if (!editor || !text) return;
    if (preferTyping) {
      var before = readEditorText(editor);
      try {
        document.execCommand('insertText', false, text);
        await sleep(45);
      } catch (e) {}
      if (readEditorText(editor) === before) {
        try {
          editor.dispatchEvent(new InputEvent('beforeinput', {
            bubbles: true,
            cancelable: true,
            inputType: 'insertText',
            data: text
          }));
          await sleep(45);
        } catch (e) {}
      }
      collapseSelectionToEnd(editor);
      return;
    }

    var beforePaste = readEditorText(editor);
    try {
      var dt = new DataTransfer();
      dt.setData('text/plain', text);
      var pasteEvent = new ClipboardEvent('paste', {
        bubbles: true,
        cancelable: true,
        clipboardData: dt
      });
      editor.dispatchEvent(pasteEvent);
      await sleep(60);
    } catch (e) {}

    if (readEditorText(editor) === beforePaste) {
      try {
        editor.dispatchEvent(new InputEvent('beforeinput', {
          bubbles: true,
          cancelable: true,
          inputType: 'insertText',
          data: text
        }));
        await sleep(60);
      } catch (e) {}
    }

    if (readEditorText(editor) === beforePaste) {
      try {
        document.execCommand('insertText', false, text);
        editor.dispatchEvent(new Event('input', { bubbles: true }));
        await sleep(60);
      } catch (e) {}
    }
  }

  async function setLexicalDraft(text, shouldFocus) {
    if (isSending) return;
    var editor = findEditor();
    if (!editor) return;
    isSyncingDraft = true;
    try {
      var target = typeof text === 'string' ? text : '';
      if (readEditorText(editor) !== target) {
        await clearLexicalEditor(editor);
        if (target.length > 0) {
          selectAllInEditor(editor);
          await sleep(25);
          await insertTextIntoEditor(editor, target, false);
        }
      }
      lastReportedWebDraft = readEditorText(editor);
      lastReportedWebDraftKey = computeConversationKey(isComposerActuallyVisible());
      if (shouldFocus) {
        collapseSelectionToEnd(editor);
      } else {
        suppressNativeFocusUntil = Date.now() + 600;
        try { editor.blur(); } catch (e) {}
      }
    } finally {
      isSyncingDraft = false;
    }
  }

  function findSlashMenuContainers(beforeSet, editor) {
    var composerRoot = findComposerRoot();
    var containers = [];
    var seen = new Set();

    function addContainer(el) {
      if (!el || !document.contains(el) || seen.has(el)) return;
      if (el === editor || el === composerRoot || (composerRoot && el.contains(composerRoot) && el !== document.body)) {
        return;
      }
      seen.add(el);
      containers.push(el);
    }

    if (editor) {
      var idsAttr = [
        editor.getAttribute('aria-controls') || '',
        editor.getAttribute('aria-owns') || ''
      ].join(' ').trim();
      if (idsAttr) {
        idsAttr.split(/\s+/).forEach(function(id) {
          if (id) addContainer(document.getElementById(id));
        });
      }
    }

    var newPortals = findNewBodyPortals(beforeSet);
    newPortals.forEach(function(p) { p.setAttribute('data-agy-scraped-portal', 'true'); });
    for (var i = newPortals.length - 1; i >= 0; i--) {
      addContainer(newPortals[i]);
    }

    var selectors = '[role="listbox"], [id*="typeahead"], [class*="typeahead"], [data-testid*="typeahead"], [data-testid*="slash"], [role="menu"], .agy-overlay';
    var matched = Array.prototype.slice.call(document.querySelectorAll(selectors));
    for (var j = matched.length - 1; j >= 0; j--) {
      addContainer(matched[j]);
    }
    return containers;
  }

  function extractSlashEntriesFromContainer(container) {
    if (!container) return [];
    var candidates = Array.prototype.slice.call(
      container.querySelectorAll('[role="option"], [role="menuitem"], .agy-overlay-item')
    );
    if (candidates.length === 0) {
      candidates = Array.prototype.slice.call(
        container.querySelectorAll('li, button, [role="button"]')
      );
    }
    if (candidates.length === 0) return [];

    var filtered = [];
    for (var i = 0; i < candidates.length; i++) {
      var el = candidates[i];
      var isNested = false;
      for (var j = 0; j < candidates.length; j++) {
        if (i !== j && candidates[j].contains(el)) {
          isNested = true;
          break;
        }
      }
      if (!isNested) filtered.push(el);
    }

    var entries = [];
    var seenCmds = {};
    var ignoreLabels = /^(close|dismiss|back|cancel|no results|no commands|no matches|loading)$/i;
    var headerWords = /^(skills?|commands?|workflows?|agents?|tools?|mcp|prompts?)$/i;

    function detectCategory(el) {
      var cur = el.previousElementSibling;
      while (cur) {
        var role = cur.getAttribute('role') || '';
        if (role === 'option' || role === 'menuitem') break;
        var txt = (cur.innerText || cur.textContent || '').trim().replace(/\s+/g, ' ');
        if (txt && txt.length <= 32 && headerWords.test(txt)) {
          return txt;
        }
        cur = cur.previousElementSibling;
      }
      var parent = el.parentElement;
      if (parent && parent !== container) {
        var heading = parent.querySelector('h1, h2, h3, h4, [role="presentation"], [data-testid*="header"]');
        if (heading && !heading.contains(el)) {
          var hTxt = (heading.innerText || heading.textContent || '').trim().replace(/\s+/g, ' ');
          if (hTxt && hTxt.length <= 32 && headerWords.test(hTxt)) return hTxt;
        }
      }
      return '';
    }

    for (var k = 0; k < filtered.length; k++) {
      var item = filtered[k];
      var raw = (item.innerText || item.textContent || '').trim();
      if (!raw) continue;
      var lines = raw.split('\n').map(function(s) { return s.trim(); }).filter(Boolean);
      if (lines.length === 0) continue;

      if (lines.length === 1) {
        var leafParts = [];
        var leaves = item.querySelectorAll('span, div, p, code');
        for (var l = 0; l < leaves.length; l++) {
          if (leaves[l].children.length === 0) {
            var lt = (leaves[l].innerText || leaves[l].textContent || '').trim();
            if (lt) leafParts.push(lt);
          }
        }
        if (leafParts.length >= 2) {
          lines = [leafParts[0], leafParts.slice(1).join(' ')];
        }
      }

      var firstLine = lines[0].replace(/\s+/g, ' ').trim();
      if (!firstLine || ignoreLabels.test(firstLine)) continue;
      if (headerWords.test(firstLine) && lines.length === 1 && !item.matches('button, [role="option"], [role="menuitem"]')) {
        continue;
      }

      var command = '';
      var label = '';
      var description = '';
      if (firstLine.charAt(0) === '/') {
        var spaceIdx = firstLine.search(/\s/);
        if (spaceIdx > 1) {
          command = firstLine.slice(0, spaceIdx);
          var restFirst = firstLine.slice(spaceIdx + 1).trim();
          description = [restFirst].concat(lines.slice(1)).filter(Boolean).join(' ').trim();
        } else {
          command = firstLine;
          description = lines.slice(1).join(' ').trim();
        }
        label = command.slice(1);
      } else {
        var firstTok = firstLine.split(/\s+/)[0];
        if (!/^[a-zA-Z0-9][a-zA-Z0-9._:-]*$/.test(firstTok)) continue;
        command = '/' + firstTok;
        label = firstTok;
        var remainder = firstLine.slice(firstTok.length).trim();
        description = [remainder].concat(lines.slice(1)).filter(Boolean).join(' ').trim();
      }

      if (!command || command.length <= 1) continue;
      var dedupe = command.toLowerCase();
      if (seenCmds[dedupe]) continue;
      seenCmds[dedupe] = true;

      entries.push({
        el: item,
        command: command,
        label: label,
        description: description,
        category: detectCategory(item)
      });
    }
    return entries;
  }

  async function waitForSlashMenuItems(timeoutMs, beforeSet, editor) {
    var deadline = Date.now() + timeoutMs;
    while (Date.now() < deadline) {
      var containers = findSlashMenuContainers(beforeSet, editor);
      for (var i = 0; i < containers.length; i++) {
        var entries = extractSlashEntriesFromContainer(containers[i]);
        if (entries.length > 0) {
          await sleep(40);
          var settled = extractSlashEntriesFromContainer(containers[i]);
          return {
            container: containers[i],
            entries: settled.length >= entries.length ? settled : entries
          };
        }
      }
      await sleep(30);
    }
    return null;
  }

  async function scrapeSlashCommands(query) {
    var editor = findEditor();
    var hasComposer = isComposerActuallyVisible();
    var convKey = computeConversationKey(hasComposer);
    if (isSending || !editor) {
      postToNative({ type: 'slashCommandsList', conversationKey: convKey, items: [], ok: false });
      return;
    }

    var body = document.body;
    var beforeSet = snapshotBodyChildren();
    var previousText = readEditorText(editor);
    beginOverlayScrape();
    isSyncingDraft = true;
    if (body) {
      body.classList.add('agy-scraping-menu');
      body.classList.add('agy-scraping-slash');
    }

    try {
      if (hasEditorContent(editor)) {
        await clearLexicalEditor(editor);
      }
      collapseSelectionToEnd(editor);
      await sleep(25);

      var triggerText = '/' + (query || '');
      await insertTextIntoEditor(editor, triggerText, true);

      var found = await waitForSlashMenuItems(850, beforeSet, editor);
      var serialized = [];
      if (found && found.entries.length > 0) {
        found.entries.forEach(function(entry) {
          knownSlashCommands[entry.command.toLowerCase()] = true;
          serialized.push({
            command: entry.command,
            label: entry.label,
            description: entry.description || '',
            category: entry.category || ''
          });
        });
      }

      var escOpts = {
        key: 'Escape', code: 'Escape', keyCode: 27, which: 27, bubbles: true, cancelable: true
      };
      try { editor.dispatchEvent(new KeyboardEvent('keydown', escOpts)); } catch (e) {}
      try { document.dispatchEvent(new KeyboardEvent('keydown', escOpts)); } catch (e) {}
      await sleep(40);

      await clearLexicalEditor(editor);
      if (previousText.length > 0) {
        selectAllInEditor(editor);
        await sleep(20);
        await insertTextIntoEditor(editor, previousText, false);
      }
      try { editor.blur(); } catch (e) {}

      postToNative({
        type: 'slashCommandsList',
        conversationKey: convKey,
        items: serialized,
        ok: serialized.length > 0
      });
    } finally {
      findNewBodyPortals(beforeSet).forEach(function(p) {
        p.removeAttribute('data-agy-scraped-portal');
      });
      if (body) {
        body.classList.remove('agy-scraping-menu');
        body.classList.remove('agy-scraping-slash');
      }
      isSyncingDraft = false;
      endOverlayScrape();
    }
  }

  function splitSlashSegments(text) {
    var segments = [];
    var regex = /(^|\s)(\/[a-zA-Z0-9][a-zA-Z0-9._:-]*)(?=\s|$)/g;
    var lastIdx = 0;
    var match;
    while ((match = regex.exec(text)) !== null) {
      var fullStart = match.index;
      var leadingWs = match[1] || '';
      var token = match[2];
      var tokenStart = fullStart + leadingWs.length;
      if (tokenStart > lastIdx) {
        segments.push({ type: 'text', value: text.slice(lastIdx, tokenStart) });
      }
      segments.push({
        type: 'slash',
        value: token,
        isLeading: tokenStart === 0
      });
      lastIdx = tokenStart + token.length;
    }
    if (lastIdx < text.length) {
      segments.push({ type: 'text', value: text.slice(lastIdx) });
    }
    return segments;
  }

  async function sendToLexical(text) {
    if (isSending) return { ok: false, error: 'Already sending' };
    var editor = findEditor();
    if (!editor) return { ok: false, error: 'Message input not found on page' };

    var body = document.body;
    var sent = false;
    isSending = true;
    try {
      var rawText = text || '';
      var trimmedText = rawText.trim();
      var hasText = trimmedText.length > 0;
      if (hasText) {
        var segments = splitSlashSegments(rawText);
        var resolvableCount = 0;
        var hasResolvableSlash = false;
        segments.forEach(function(seg) {
          if (seg.type === 'slash' && (seg.isLeading || !!knownSlashCommands[seg.value.toLowerCase()])) {
            if (resolvableCount < 5) {
              seg.shouldResolve = true;
              resolvableCount++;
              hasResolvableSlash = true;
            }
          }
        });

        var nonWsSegments = segments.filter(function(s) {
          return s.type === 'slash' || (s.value && s.value.trim().length > 0);
        });
        var hadOnlySingleSlash = nonWsSegments.length === 1 && nonWsSegments[0].type === 'slash' && !!nonWsSegments[0].shouldResolve;

        if (hasResolvableSlash) {
          await clearLexicalEditor(editor);
          if (body) {
            body.classList.add('agy-scraping-menu');
            body.classList.add('agy-scraping-slash');
          }
          var slashBeforeSet = snapshotBodyChildren();
          try {
            for (var s = 0; s < segments.length; s++) {
              var seg = segments[s];
              if (seg.type !== 'slash' || !seg.shouldResolve) {
                collapseSelectionToEnd(editor);
                await sleep(20);
                await insertTextIntoEditor(editor, seg.value, false);
                continue;
              }

              var tok = seg.value;
              var segBeforeSet = snapshotBodyChildren();
              collapseSelectionToEnd(editor);
              await sleep(20);
              await insertTextIntoEditor(editor, tok, true);

              var foundMenu = await waitForSlashMenuItems(450, segBeforeSet, editor);
              if (!foundMenu && tok.length > 1 && readEditorText(editor).trim() === tok) {
                await clearLexicalEditor(editor);
                collapseSelectionToEnd(editor);
                await sleep(20);
                await insertTextIntoEditor(editor, '/', true);
                await sleep(150);
                await insertTextIntoEditor(editor, tok.slice(1), true);
                foundMenu = await waitForSlashMenuItems(300, segBeforeSet, editor);
              }

              var matchedEntry = null;
              if (foundMenu && foundMenu.entries.length > 0) {
                var tokLower = tok.toLowerCase();
                var labelLower = tok.slice(1).toLowerCase();
                matchedEntry = foundMenu.entries.find(function(e) {
                  return e.command.toLowerCase() === tokLower || e.label.toLowerCase() === labelLower;
                });
              }

              if (matchedEntry && matchedEntry.el) {
                clickElementSafely(matchedEntry.el);
                await sleep(120);
                if (hadOnlySingleSlash && !hasEditorContent(editor)) {
                  try { editor.blur(); } catch (e) {}
                  sent = true;
                  lastReportedWebDraft = '';
                  setTimeout(function() { reportComposerState(true); }, 150);
                  return { ok: true };
                }
              } else {
                var esc = {
                  key: 'Escape', code: 'Escape', keyCode: 27, which: 27, bubbles: true, cancelable: true
                };
                try { editor.dispatchEvent(new KeyboardEvent('keydown', esc)); } catch (e) {}
                try { document.dispatchEvent(new KeyboardEvent('keydown', esc)); } catch (e) {}
                await sleep(30);
              }
            }
          } finally {
            findNewBodyPortals(slashBeforeSet).forEach(function(p) {
              p.removeAttribute('data-agy-scraped-portal');
            });
            if (body) {
              body.classList.remove('agy-scraping-menu');
              body.classList.remove('agy-scraping-slash');
            }
          }

          if (!hasEditorContent(editor)) {
            selectAllInEditor(editor);
            await sleep(20);
            await insertTextIntoEditor(editor, rawText, false);
          }
        } else {
          selectAllInEditor(editor);
          await sleep(30);

          var existingText = readEditorText(editor).trim();
          var alreadyReady = existingText === trimmedText && isSendButtonEnabled();

          if (!alreadyReady) {
            if (hasEditorContent(editor)) {
              await clearLexicalEditor(editor);
            }

            selectAllInEditor(editor);
            await sleep(25);
            await insertTextIntoEditor(editor, rawText, false);
          }
        }

        if (!hasEditorContent(editor)) {
          try { editor.blur(); } catch (e) {}
          return { ok: false, error: 'Could not insert text into web composer' };
        }
      }

      // Wait for Send button to become enabled, then click
      var deadline = Date.now() + 1200;
      while (Date.now() < deadline) {
        var sendBtn = findSendButton();
        if (sendBtn && !sendBtn.disabled && sendBtn.getAttribute('aria-disabled') !== 'true') {
          try { sendBtn.click(); } catch (e) { triggerElementClick(sendBtn); }
          sent = true;
          break;
        }
        await sleep(30);
      }

      // Fallback: Enter key on Lexical editor
      if (!sent && hasText) {
        editor.focus({ preventScroll: true });
        editor.dispatchEvent(new KeyboardEvent('keydown', {
          key: 'Enter',
          code: 'Enter',
          keyCode: 13,
          which: 13,
          bubbles: true,
          cancelable: true
        }));
        await sleep(100);
        sent = !hasEditorContent(editor);
      }

      try { editor.blur(); } catch (e) {}
      if (sent) {
        lastReportedWebDraft = '';
      }
      setTimeout(function() { reportComposerState(true); }, 150);
      return sent ? { ok: true } : { ok: false, error: 'Send button did not activate' };
    } finally {
      if (body) {
        body.classList.remove('agy-scraping-menu');
        body.classList.remove('agy-scraping-slash');
      }
      isSending = false;
    }
  }

  // 7b. Reconstruct files from chunked base64 transfer and attach directly to React's file input
  function base64ToUint8Array(b64) {
    var binary = atob(b64);
    var len = binary.length;
    var bytes = new Uint8Array(len);
    for (var i = 0; i < len; i++) {
      bytes[i] = binary.charCodeAt(i);
    }
    return bytes;
  }

  async function commitAttachedFiles(batchId) {
    var batch = pendingAttachBatches[batchId];
    delete pendingAttachBatches[batchId];
    if (!batch || !batch.files || !batch.files.length) {
      postToNative({ type: 'attachResult', ok: false, names: [], error: 'No files received' });
      return;
    }

    try {
      var dt = new DataTransfer();
      var names = [];
      for (var i = 0; i < batch.files.length; i++) {
        var entry = batch.files[i];
        if (!entry) continue;
        var b64 = entry.chunks.join('');
        var bytes = base64ToUint8Array(b64);
        var file = new File([bytes], entry.name || ('file_' + i), {
          type: entry.mimeType || 'application/octet-stream',
          lastModified: Date.now()
        });
        dt.items.add(file);
        names.push(file.name);
      }

      if (!dt.files.length) {
        postToNative({ type: 'attachResult', ok: false, names: [], error: 'Failed to decode files' });
        return;
      }

      var fileInput = findFileInput() || document.querySelector('input[type="file"]');
      var attached = false;

      if (fileInput) {
        try {
          var filesDesc = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'files');
          if (filesDesc && typeof filesDesc.set === 'function') {
            filesDesc.set.call(fileInput, dt.files);
          } else {
            fileInput.files = dt.files;
          }
          fileInput.dispatchEvent(new Event('input', { bubbles: true }));
          fileInput.dispatchEvent(new Event('change', { bubbles: true }));
          attached = true;
        } catch (e) {}
      }

      // Fallback: dispatch paste/drop with files onto Lexical editor if no file input found
      if (!attached) {
        var editor = findEditor();
        if (editor) {
          editor.focus({ preventScroll: true });
          editor.dispatchEvent(new ClipboardEvent('paste', {
            bubbles: true,
            cancelable: true,
            clipboardData: dt
          }));
          try { editor.blur(); } catch (e) {}
          attached = true;
        }
      }

      await sleep(80);
      reportComposerState(true);
      postToNative({
        type: 'attachResult',
        ok: attached,
        names: attached ? names : [],
        error: attached ? '' : 'File input not found on page'
      });
    } catch (e) {
      postToNative({
        type: 'attachResult',
        ok: false,
        names: [],
        error: (e && e.message) ? String(e.message) : 'Failed to attach files'
      });
    }
  }

  function clearWebAttachments() {
    var card = findComposerCard();
    if (card) {
      var removeBtns = card.querySelectorAll(
        'button[aria-label*="Remove" i], button[aria-label*="Delete" i], button[aria-label*="Dismiss" i], button[aria-label*="Clear" i]'
      );
      removeBtns.forEach(function(btn) {
        triggerElementClick(btn);
      });
    }
    var fileInput = findFileInput();
    if (fileInput) {
      try { fileInput.value = ''; } catch (e) {}
    }
    setTimeout(function() { reportComposerState(true); }, 100);
  }

  // 8. Menu / mobile drawer scraping & selection for Model and Permissions pickers
  function snapshotBodyChildren() {
    var set = new Set();
    if (document.body) {
      Array.prototype.slice.call(document.body.children).forEach(function(c) { set.add(c); });
    }
    return set;
  }

  function findNewBodyPortals(beforeSet) {
    if (!document.body || !beforeSet) return [];
    return Array.prototype.slice.call(document.body.children).filter(function(c) {
      if (beforeSet.has(c)) return false;
      var tag = (c.tagName || '').toLowerCase();
      return tag !== 'script' && tag !== 'style';
    });
  }

  function extractOverlayItems(container) {
    if (!container) return [];
    // Collect ALL candidate items in DOM order: Antigravity's .agy-overlay-item rows,
    // ARIA menu/option items, and mobile collapsible/button triggers (e.g. models with effort submenus)
    var candidates = Array.prototype.slice.call(
      container.querySelectorAll(
        '.agy-overlay-item, [role="menuitem"], [role="menuitemradio"], [role="option"], [aria-haspopup="menu"], button, [role="button"]'
      )
    );
    var filtered = [];
    for (var i = 0; i < candidates.length; i++) {
      var el = candidates[i];
      var isNested = false;
      for (var j = 0; j < candidates.length; j++) {
        if (i !== j && candidates[j].contains(el)) {
          isNested = true;
          break;
        }
      }
      if (isNested) continue;
      var txt = (el.innerText || el.textContent || '').trim();
      if (!txt) continue;
      var aria = (el.getAttribute('aria-label') || '').toLowerCase();
      if (aria === 'close' || aria === 'dismiss' || aria === 'back') continue;
      filtered.push(el);
    }
    return filtered;
  }

  async function waitForOverlayItems(timeoutMs, beforeSet) {
    var deadline = Date.now() + timeoutMs;
    while (Date.now() < deadline) {
      // Tag any newly mounted portals immediately so CSS hides them even on mobile sheets
      var newPortals = findNewBodyPortals(beforeSet);
      newPortals.forEach(function(p) { p.setAttribute('data-agy-scraped-portal', 'true'); });

      // Check newly mounted portals first (most accurate for Base UI / mobile bottom sheets)
      for (var i = newPortals.length - 1; i >= 0; i--) {
        var portalItems = extractOverlayItems(newPortals[i]);
        if (portalItems.length > 0) {
          return { container: newPortals[i], items: portalItems, portals: newPortals };
        }
      }

      // Fallback: check all visible ARIA menu / listbox / dialog overlays (newest first)
      var overlays = Array.prototype.slice.call(
        document.querySelectorAll('[role="menu"], [role="listbox"], [role="dialog"], [aria-modal="true"], .agy-overlay')
      );
      for (var j = overlays.length - 1; j >= 0; j--) {
        var overlay = overlays[j];
        var rect = overlay.getBoundingClientRect();
        if (rect.width <= 0 && rect.height <= 0) continue;
        var items = extractOverlayItems(overlay);
        if (items.length > 0) {
          return { container: overlay, items: items, portals: newPortals };
        }
      }

      await sleep(25);
    }
    return null;
  }

  async function openTriggerOverlay(trigger) {
    if (!trigger) return;
    if (trigger.getAttribute('aria-expanded') === 'true') return;
    // Use plain click() first so Base UI doesn't double-toggle open+closed on pointerdown+click
    try { trigger.click(); } catch (e) {}
    await sleep(60);
    if (trigger.getAttribute('aria-expanded') !== 'true') {
      var hasOverlay = !!document.querySelector('[role="menu"], [role="listbox"], [role="dialog"], [aria-modal="true"]');
      if (!hasOverlay) {
        triggerElementClick(trigger);
      }
    }
  }

  async function closeOpenOverlay(trigger, found, beforeSet) {
    var targets = [];
    if (found && found.container) targets.push(found.container);
    targets.push(document);
    targets.forEach(function(t) {
      try {
        t.dispatchEvent(new KeyboardEvent('keydown', {
          key: 'Escape', code: 'Escape', keyCode: 27, which: 27, bubbles: true, cancelable: true
        }));
      } catch (e) {}
    });
    await sleep(40);

    // If still open, try explicit close button or backdrop click inside newly added portals
    var remainingPortals = findNewBodyPortals(beforeSet);
    if (remainingPortals.length > 0) {
      remainingPortals.forEach(function(p) {
        var closeBtn = p.querySelector('button[aria-label*="Close" i], button[aria-label*="Dismiss" i]');
        if (closeBtn) {
          try { closeBtn.click(); } catch (e) {}
        } else {
          var backdrop = p.querySelector('[data-base-ui-backdrop], [class*="backdrop"], [class*="overlay"]');
          if (backdrop && backdrop !== found?.container) {
            try { backdrop.click(); } catch (e) {}
          }
        }
      });
      await sleep(40);
    }

    if (trigger && trigger.getAttribute('aria-expanded') === 'true') {
      try { trigger.click(); } catch (e) {}
      await sleep(40);
    }

    findNewBodyPortals(beforeSet).forEach(function(p) {
      p.removeAttribute('data-agy-scraped-portal');
    });
  }

  function parseModelMenuItem(item, currentModelLower) {
    var rawText = (item.innerText || item.textContent || '').trim();
    var fullText = rawText.replace(/\s+/g, ' ');
    if (!fullText || /^(view usage|model|close|back)$/i.test(fullText)) {
      return null;
    }

    var effortEl = item.querySelector('span.opacity-70');
    var effort = effortEl ? (effortEl.innerText || effortEl.textContent || '').trim().replace(/\s+/g, ' ') : '';

    // Pick a leaf span for the model name so wrapper spans containing "\nHigh" never leak into name
    var leafSpans = Array.prototype.slice.call(item.querySelectorAll('span')).filter(function(s) {
      if (s === effortEl || (effortEl && (s.contains(effortEl) || effortEl.contains(s)))) return false;
      if (s.children.length > 0) return false;
      var t = (s.innerText || s.textContent || '').trim();
      if (!t || /^(New|Notice|Unavailable)$/i.test(t)) return false;
      return true;
    });

    var lines = rawText.split('\n').map(function(s) { return s.trim(); }).filter(Boolean);
    var name = leafSpans.length > 0
      ? (leafSpans[0].innerText || leafSpans[0].textContent || '').trim().replace(/\s+/g, ' ')
      : (lines[0] || fullText).replace(/\s+/g, ' ');

    if (!effort && lines.length > 1) {
      var second = lines[1];
      if (!/^(New|Notice|Unavailable)$/i.test(second) && second !== name) {
        effort = second;
      }
    }

    var badge = '';
    if (/\bUnavailable\b/i.test(fullText)) badge = 'Unavailable';
    else if (/\bNotice\b/i.test(fullText)) badge = 'Notice';
    else if (/\bNew\b/i.test(fullText)) badge = 'New';

    var disabled = item.getAttribute('aria-disabled') === 'true' ||
      item.hasAttribute('disabled') ||
      badge === 'Unavailable';

    var combinedLower = (name + (effort ? ' ' + effort : '')).trim().toLowerCase();
    var isSelected = item.getAttribute('aria-checked') === 'true' ||
      item.getAttribute('aria-selected') === 'true' ||
      item.getAttribute('data-selected') === 'true' ||
      (currentModelLower && (
        combinedLower === currentModelLower ||
        fullText.toLowerCase().indexOf(currentModelLower) === 0
      ));

    return {
      name: name,
      effort: effort,
      badge: badge,
      fullText: fullText,
      disabled: disabled,
      isSelected: !!isSelected
    };
  }

  async function scrapeModels() {
    var trigger = findModelTrigger();
    if (!trigger) {
      postToNative({ type: 'modelsList', models: [], hasViewUsage: false });
      return;
    }

    var currentModelLower = extractTriggerLabel(trigger, /^Select model,?\s*/i).toLowerCase();
    var beforeSet = snapshotBodyChildren();
    var body = document.body;
    beginOverlayScrape();
    if (body) body.classList.add('agy-scraping-menu');

    try {
      await openTriggerOverlay(trigger);
      var found = await waitForOverlayItems(800, beforeSet);
      var models = [];
      var hasViewUsage = false;
      if (found) {
        found.items.forEach(function(item) {
          var txt = (item.innerText || item.textContent || '').trim().replace(/\s+/g, ' ');
          if (/^view usage$/i.test(txt)) {
            hasViewUsage = true;
            return;
          }
          var parsed = parseModelMenuItem(item, currentModelLower);
          if (parsed) models.push(parsed);
        });
      }
      await closeOpenOverlay(trigger, found, beforeSet);
      postToNative({ type: 'modelsList', models: models, hasViewUsage: hasViewUsage });
    } finally {
      if (body) body.classList.remove('agy-scraping-menu');
      endOverlayScrape();
    }
  }

  function parseUsageText(rawText) {
    var lines = (rawText || '').split('\n').map(function(s) { return s.trim(); }).filter(Boolean);
    // If the mobile drawer keeps the previous "Select Model" panel mounted before the "Usage" panel,
    // start parsing right after the last standalone "Usage" heading.
    var usageStartIdx = -1;
    for (var u = lines.length - 1; u >= 0; u--) {
      if (/^usage$/i.test(lines[u])) {
        usageStartIdx = u;
        break;
      }
    }
    if (usageStartIdx !== -1) {
      lines = lines.slice(usageStartIdx + 1);
    }

    var sections = [];
    var currentSection = null;
    var currentItem = null;

    function ensureSection(defaultTitle) {
      if (!currentSection) {
        currentSection = { title: defaultTitle || 'Usage', items: [] };
        sections.push(currentSection);
      }
      return currentSection;
    }

    for (var i = 0; i < lines.length; i++) {
      var line = lines[i];
      if (/^(usage|back|close|view usage|model)$/i.test(line)) continue;

      // Pure percentage line (e.g. "91% left", "100% left")
      var pctOnly = line.match(/^(\d{1,3})%\s*(left|remaining|used)?$/i);
      if (pctOnly) {
        if (currentItem) {
          currentItem.percentLeft = parseInt(pctOnly[1], 10);
          currentItem.percentText = line;
        }
        continue;
      }

      // Reset timer line (e.g. "Resets in 6d 21h", "Resets in 2h 24m")
      if (/^resets?\b/i.test(line)) {
        if (currentItem) {
          currentItem.resetText = line;
        }
        continue;
      }

      // Limit / quota row (e.g. "Weekly limit", "5h limit", or "Weekly limit 91% left")
      var isLimitRow = /\blimit\b/i.test(line) ||
        /^\d+\s*[hdwm]\b/i.test(line) ||
        /^(weekly|daily|hourly|monthly|session|credits?)\b/i.test(line);
      if (isLimitRow) {
        var inlinePct = line.match(/(\d{1,3})%\s*(left|remaining|used)?/i);
        var cleanLabel = inlinePct ? line.replace(inlinePct[0], '').trim() : line;
        var sec = ensureSection('Usage');
        currentItem = {
          label: cleanLabel || line,
          percentLeft: inlinePct ? parseInt(inlinePct[1], 10) : -1,
          percentText: inlinePct ? inlinePct[0].trim() : '',
          resetText: ''
        };
        sec.items.push(currentItem);
        continue;
      }

      // Section heading (e.g. "Gemini Models", "Claude and GPT models")
      currentSection = { title: line, items: [] };
      sections.push(currentSection);
      currentItem = null;
    }

    return sections.filter(function(s) { return s.items.length > 0; });
  }

  async function scrapeUsage() {
    var trigger = findModelTrigger();
    if (!trigger) {
      postToNative({ type: 'usageLoaded', sections: [] });
      return;
    }

    var beforeSet = snapshotBodyChildren();
    var body = document.body;
    beginOverlayScrape();
    if (body) body.classList.add('agy-scraping-menu');

    try {
      await openTriggerOverlay(trigger);
      var found = await waitForOverlayItems(800, beforeSet);
      var sections = [];
      if (found) {
        var usageItem = found.items.find(function(item) {
          var txt = (item.innerText || item.textContent || '').trim().replace(/\s+/g, ' ');
          return /^view usage$/i.test(txt) || /\bview usage\b/i.test(txt);
        });
        if (usageItem) {
          try { usageItem.click(); } catch (e) { triggerElementClick(usageItem); }

          // Wait for Usage sub-view to render percentages (e.g. "91% left")
          var deadline = Date.now() + 2500;
          var usageText = '';
          while (Date.now() < deadline) {
            await sleep(40);
            var portals = findNewBodyPortals(beforeSet);
            portals.forEach(function(p) { p.setAttribute('data-agy-scraped-portal', 'true'); });
            var candidates = portals.slice();
            if (found.container && document.contains(found.container)) {
              candidates.push(found.container);
            }
            var extraOverlays = Array.prototype.slice.call(
              document.querySelectorAll('[role="dialog"], [role="menu"], [aria-modal="true"], .agy-overlay')
            );
            extraOverlays.forEach(function(o) {
              if (candidates.indexOf(o) === -1) candidates.push(o);
            });

            for (var c = 0; c < candidates.length; c++) {
              var txt = (candidates[c].innerText || candidates[c].textContent || '').trim();
              if (/\d{1,3}%\s*(left|remaining|used)/i.test(txt)) {
                usageText = txt;
                break;
              }
            }
            if (usageText) {
              await sleep(60);
              // Re-read once settled in case all quota sections finished rendering
              for (var r = 0; r < candidates.length; r++) {
                var settled = (candidates[r].innerText || candidates[r].textContent || '').trim();
                if (settled.length >= usageText.length && /\d{1,3}%\s*(left|remaining|used)/i.test(settled)) {
                  usageText = settled;
                }
              }
              break;
            }
          }

          if (usageText) {
            sections = parseUsageText(usageText);
          }
        }
        await closeOpenOverlay(trigger, found, beforeSet);
      }
      if (document.activeElement && typeof document.activeElement.blur === 'function') {
        try { document.activeElement.blur(); } catch (e) {}
      }
      postToNative({ type: 'usageLoaded', sections: sections });
    } finally {
      findNewBodyPortals(beforeSet).forEach(function(p) {
        p.removeAttribute('data-agy-scraped-portal');
      });
      if (body) body.classList.remove('agy-scraping-menu');
      endOverlayScrape();
    }
  }

  async function openUsage() {
    var trigger = findModelTrigger();
    if (!trigger) return;
    var beforeSet = snapshotBodyChildren();
    var body = document.body;
    if (body) body.classList.add('agy-scraping-menu');

    try {
      await openTriggerOverlay(trigger);
      var found = await waitForOverlayItems(800, beforeSet);
      if (found) {
        var usageItem = found.items.find(function(item) {
          var txt = (item.innerText || item.textContent || '').trim().replace(/\s+/g, ' ');
          return /^view usage$/i.test(txt) || /\bview usage\b/i.test(txt);
        });
        // Remove scraping class right before clicking so the Usage modal/view opens visibly
        findNewBodyPortals(beforeSet).forEach(function(p) {
          p.removeAttribute('data-agy-scraped-portal');
        });
        if (body) body.classList.remove('agy-scraping-menu');
        if (usageItem) {
          try { usageItem.click(); } catch (e) { triggerElementClick(usageItem); }
        } else {
          await closeOpenOverlay(trigger, found, beforeSet);
        }
      }
    } finally {
      findNewBodyPortals(beforeSet).forEach(function(p) {
        p.removeAttribute('data-agy-scraped-portal');
      });
      if (body) body.classList.remove('agy-scraping-menu');
    }
  }

  function findMatchingItem(items, targetFull, targetName) {
    var fLower = (targetFull || '').trim().toLowerCase();
    var nLower = (targetName || '').trim().toLowerCase();
    return items.find(function(item) {
      return (item.innerText || item.textContent || '').trim().replace(/\s+/g, ' ').toLowerCase() === fLower;
    }) || items.find(function(item) {
      var txt = (item.innerText || item.textContent || '').trim().replace(/\s+/g, ' ').toLowerCase();
      return nLower && txt.indexOf(nLower) === 0;
    });
  }

  function findSubOptionElements(foundContainer, beforeItemsSet, beforePortalsSet, parentEl) {
    // 1. Check newly mounted submenu portals (Base UI nested Menu.Portal)
    var subPortals = findNewBodyPortals(beforePortalsSet);
    subPortals.forEach(function(p) { p.setAttribute('data-agy-scraped-portal', 'true'); });
    for (var i = subPortals.length - 1; i >= 0; i--) {
      var pItems = extractOverlayItems(subPortals[i]);
      if (pItems.length > 0) return pItems;
    }

    // 2. Check for additional [role="menu"] overlays that appeared inside existing portals
    var allMenus = Array.prototype.slice.call(document.querySelectorAll('[role="menu"], [role="listbox"]'));
    for (var m = allMenus.length - 1; m >= 0; m--) {
      if (foundContainer && allMenus[m] === foundContainer) continue;
      if (foundContainer && foundContainer.contains(allMenus[m])) {
        var nestedItems = extractOverlayItems(allMenus[m]).filter(function(el) { return !beforeItemsSet.has(el); });
        if (nestedItems.length > 0) return nestedItems;
      }
    }

    // 3. Check for newly rendered/expanded items inside the same container (mobile accordion / drill-down sheet)
    if (foundContainer && document.contains(foundContainer)) {
      var currentItems = extractOverlayItems(foundContainer);
      var addedItems = currentItems.filter(function(el) {
        return !beforeItemsSet.has(el) && el !== parentEl;
      });
      if (addedItems.length > 0) return addedItems;
    }

    return [];
  }

  function activateSubmenuOrItem(el) {
    try { el.click(); } catch (e) {}
    // Base UI desktop submenu triggers may open on pointer/mouse hover
    if (el.getAttribute('aria-haspopup') === 'menu' || el.getAttribute('aria-expanded') === 'false') {
      var rect = el.getBoundingClientRect();
      var opts = {
        bubbles: true,
        cancelable: true,
        view: window,
        clientX: rect.left + rect.width / 2,
        clientY: rect.top + rect.height / 2
      };
      try { el.dispatchEvent(new PointerEvent('pointerenter', opts)); } catch (e) {}
      try { el.dispatchEvent(new PointerEvent('pointermove', opts)); } catch (e) {}
      try { el.dispatchEvent(new MouseEvent('mouseover', opts)); } catch (e) {}
      try { el.dispatchEvent(new MouseEvent('mousemove', opts)); } catch (e) {}
    }
  }

  async function selectModel(fullText, name, subFullText, subName) {
    var trigger = findModelTrigger();
    if (!trigger) {
      postToNative({ type: 'modelSelectResult', done: true });
      return;
    }
    var prevModel = extractTriggerLabel(trigger, /^Select model,?\s*/i).toLowerCase();
    var beforeSet = snapshotBodyChildren();
    var body = document.body;
    beginOverlayScrape();
    if (body) body.classList.add('agy-scraping-menu');

    try {
      await openTriggerOverlay(trigger);
      var found = await waitForOverlayItems(800, beforeSet);
      if (!found) {
        postToNative({ type: 'modelSelectResult', done: true });
        return;
      }

      var match = findMatchingItem(found.items, fullText, name);
      if (!match) {
        await closeOpenOverlay(trigger, found, beforeSet);
        postToNative({ type: 'modelSelectResult', done: true });
        return;
      }

      var beforeItemsSet = new Set(found.items);
      var beforeClickPortals = snapshotBodyChildren();
      activateSubmenuOrItem(match);

      // Wait briefly to see whether clicking directly selected the model OR opened effort sub-options
      var subItems = [];
      var waitDeadline = Date.now() + (subFullText ? 650 : 280);
      while (Date.now() < waitDeadline) {
        await sleep(30);
        var nowModel = extractTriggerLabel(trigger, /^Select model,?\s*/i).toLowerCase();
        var overlayClosed = trigger.getAttribute('aria-expanded') !== 'true' &&
          findNewBodyPortals(beforeSet).length === 0;
        if (!subFullText && (overlayClosed || (nowModel && nowModel !== prevModel))) {
          break;
        }
        subItems = findSubOptionElements(found.container, beforeItemsSet, beforeClickPortals, match);
        if (subItems.length > 0) break;
      }

      if (subFullText) {
        // Step 2: user chose a specific effort/sub-option — click it
        if (subItems.length > 0) {
          var subMatch = findMatchingItem(subItems, subFullText, subName);
          if (subMatch) {
            try { subMatch.click(); } catch (e) { triggerElementClick(subMatch); }
            await sleep(80);
          }
        }
        await closeOpenOverlay(trigger, found, beforeSet);
        await sleep(60);
        reportComposerState(true);
        postToNative({ type: 'modelSelectResult', done: true });
      } else if (subItems.length > 0) {
        // Step 1 opened an effort/variant submenu — return those options to the native sheet
        var parsedSubs = [];
        subItems.forEach(function(item) {
          var parsed = parseModelMenuItem(item, prevModel);
          if (parsed) parsedSubs.push(parsed);
        });
        await closeOpenOverlay(trigger, found, beforeSet);
        if (parsedSubs.length > 0) {
          postToNative({
            type: 'modelSubOptions',
            parentName: name || fullText || '',
            parentFullText: fullText || name || '',
            options: parsedSubs
          });
        } else {
          reportComposerState(true);
          postToNative({ type: 'modelSelectResult', done: true });
        }
      } else {
        // Direct single-step selection completed
        if (findNewBodyPortals(beforeSet).length > 0 || trigger.getAttribute('aria-expanded') === 'true') {
          await closeOpenOverlay(trigger, found, beforeSet);
        }
        await sleep(60);
        reportComposerState(true);
        postToNative({ type: 'modelSelectResult', done: true });
      }
    } finally {
      if (body) body.classList.remove('agy-scraping-menu');
      endOverlayScrape();
    }
  }

  async function scrapePermissions() {
    var trigger = findPermissionsTrigger();
    if (!trigger) {
      postToNative({ type: 'permissionsList', items: [] });
      return;
    }

    var currentLower = extractTriggerLabel(trigger, /^Agent permissions preset selector,?\s*/i).toLowerCase();
    var beforeSet = snapshotBodyChildren();
    var body = document.body;
    beginOverlayScrape();
    if (body) body.classList.add('agy-scraping-menu');

    try {
      await openTriggerOverlay(trigger);
      var found = await waitForOverlayItems(800, beforeSet);
      var options = [];
      if (found) {
        found.items.forEach(function(item) {
          var lines = (item.innerText || item.textContent || '').split('\n').map(function(s) { return s.trim(); }).filter(Boolean);
          if (!lines.length) return;
          var label = lines[0];
          if (/^(permissions|close)$/i.test(label)) return;
          var desc = lines.slice(1).join(' ');
          var isSelected = item.getAttribute('aria-checked') === 'true' ||
            item.getAttribute('aria-selected') === 'true' ||
            (currentLower && label.toLowerCase() === currentLower);
          options.push({ label: label, description: desc, isSelected: !!isSelected });
        });
      }
      await closeOpenOverlay(trigger, found, beforeSet);
      postToNative({ type: 'permissionsList', items: options });
    } finally {
      if (body) body.classList.remove('agy-scraping-menu');
      endOverlayScrape();
    }
  }

  async function selectPermission(label) {
    var trigger = findPermissionsTrigger();
    if (!trigger) return;
    var beforeSet = snapshotBodyChildren();
    var body = document.body;
    beginOverlayScrape();
    if (body) body.classList.add('agy-scraping-menu');

    try {
      await openTriggerOverlay(trigger);
      var found = await waitForOverlayItems(800, beforeSet);
      if (found) {
        var target = (label || '').trim().toLowerCase();
        var match = found.items.find(function(item) {
          var firstLine = ((item.innerText || item.textContent || '').split('\n')[0] || '').trim().toLowerCase();
          return firstLine === target;
        });
        if (match) {
          try { match.click(); } catch (e) { triggerElementClick(match); }
          await sleep(60);
        } else {
          await closeOpenOverlay(trigger, found, beforeSet);
        }
      }
      await sleep(80);
      reportComposerState(true);
    } finally {
      if (body) body.classList.remove('agy-scraping-menu');
      endOverlayScrape();
    }
  }

  function dispatchEscape() {
    var active = document.activeElement || document.body || document.documentElement;
    if (!active) return;
    var opts = {
      key: 'Escape',
      code: 'Escape',
      keyCode: 27,
      which: 27,
      bubbles: true,
      cancelable: true,
      view: window
    };
    active.dispatchEvent(new KeyboardEvent('keydown', opts));
    active.dispatchEvent(new KeyboardEvent('keyup', opts));
  }

  function isElementVisible(el) {
    if (!el || !document.contains(el)) return false;
    var cur = el;
    while (cur && cur !== document.documentElement) {
      if (cur.hidden || cur.getAttribute('aria-hidden') === 'true') return false;
      var cs = window.getComputedStyle(cur);
      if (cs.display === 'none' || cs.visibility === 'hidden' || parseFloat(cs.opacity) === 0) {
        return false;
      }
      cur = cur.parentElement;
    }
    var r = el.getBoundingClientRect();
    return r.width > 0 && r.height > 0 &&
      r.right > 0 && r.left < window.innerWidth &&
      r.bottom > 0 && r.top < window.innerHeight;
  }

  function isConversationListVisible() {
    var sidebar = document.querySelector(
      '[data-testid="conversation-list-sidebar"], [data-sidebar-scroll-container="true"]'
    );
    if (!sidebar || !isElementVisible(sidebar)) return false;
    var r = sidebar.getBoundingClientRect();
    if (!(r.width > 60 && r.height > 100 && r.right > 20 && r.left < window.innerWidth - 20)) {
      return false;
    }
    // Verify the sidebar is not obscured underneath a full-screen conversation pane.
    // Probe two vertical points so a small toast/banner cannot cause a false negative.
    var cx = Math.max(1, Math.min(window.innerWidth - 1, r.left + r.width / 2));
    var probeYs = [
      Math.max(1, Math.min(window.innerHeight - 1, r.top + Math.min(r.height * 0.3, 140))),
      Math.max(1, Math.min(window.innerHeight - 1, r.top + r.height * 0.55))
    ];
    for (var i = 0; i < probeYs.length; i++) {
      var topEl = document.elementFromPoint(cx, probeYs[i]);
      if (topEl && (sidebar.contains(topEl) || topEl.contains(sidebar))) {
        return true;
      }
    }
    return false;
  }

  function clickElementSafely(el) {
    if (!el) return false;
    try {
      el.click();
      return true;
    } catch (e) {
      try {
        triggerElementClick(el);
        return true;
      } catch (e2) {
        return false;
      }
    }
  }

  function dismissOpenWebOverlay() {
    var overlays = Array.prototype.slice.call(
      document.querySelectorAll('[role="dialog"], [aria-modal="true"], [role="menu"], [role="listbox"], .agy-overlay')
    );
    var visibleOverlay = null;
    for (var i = overlays.length - 1; i >= 0; i--) {
      var ov = overlays[i];
      if (ov.getAttribute('data-agy-scraped-portal') === 'true') continue;
      if (!isElementVisible(ov)) continue;
      var r = ov.getBoundingClientRect();
      if (r.width >= 40 && r.height >= 40) {
        visibleOverlay = ov;
        break;
      }
    }
    if (!visibleOverlay) return false;

    var opts = {
      key: 'Escape',
      code: 'Escape',
      keyCode: 27,
      which: 27,
      bubbles: true,
      cancelable: true,
      view: window
    };
    try { visibleOverlay.dispatchEvent(new KeyboardEvent('keydown', opts)); } catch (e) {}
    try { document.dispatchEvent(new KeyboardEvent('keydown', opts)); } catch (e) {}

    if (isElementVisible(visibleOverlay)) {
      var closeBtn = visibleOverlay.querySelector(
        'button[aria-label*="Close" i], button[aria-label*="Dismiss" i], button[title*="Close" i], button[aria-label*="Hide" i], button[aria-label*="Collapse" i], button[aria-label*="Back" i]'
      );
      if (closeBtn && isElementVisible(closeBtn)) {
        clickElementSafely(closeBtn);
      } else {
        var backdrop = document.querySelector('[data-base-ui-backdrop], [class*="backdrop"]');
        if (backdrop && backdrop !== visibleOverlay && !visibleOverlay.contains(backdrop) && isElementVisible(backdrop)) {
          triggerElementClick(backdrop);
        }
      }
    }
    scheduleNavigationCheck();
    return true;
  }

  function isPanelVisibleOnTop(panel) {
    if (!panel || !isElementVisible(panel)) return false;
    var r = panel.getBoundingClientRect();
    if (!(r.width > 60 && r.height > 100 && r.right > 20 && r.left < window.innerWidth - 20)) {
      return false;
    }
    var cx = Math.max(1, Math.min(window.innerWidth - 1, r.left + r.width / 2));
    var probeYs = [
      Math.max(1, Math.min(window.innerHeight - 1, r.top + Math.min(r.height * 0.3, 140))),
      Math.max(1, Math.min(window.innerHeight - 1, r.top + r.height * 0.55))
    ];
    for (var i = 0; i < probeYs.length; i++) {
      var topEl = document.elementFromPoint(cx, probeYs[i]);
      if (topEl && (panel.contains(topEl) || topEl.contains(panel))) {
        return true;
      }
    }
    return false;
  }

  function getButtonLabelText(el) {
    if (!el) return '';
    var aria = (el.getAttribute('aria-label') || '').trim();
    var title = (el.getAttribute('title') || '').trim();
    var testId = (el.getAttribute('data-testid') || '').trim();
    var tooltipId = (el.getAttribute('data-tooltip-id') || '').trim();
    var tooltipContent = (el.getAttribute('data-tooltip-content') || '').trim();
    var text = (el.textContent || '').trim().replace(/\s+/g, ' ');
    return (aria + ' ' + title + ' ' + testId + ' ' + tooltipId + ' ' + tooltipContent + ' ' + text).trim();
  }

  function getButtonSvgMeta(el) {
    if (!el) return '';
    var svg = el.querySelector('svg');
    if (!svg) return '';
    return ((svg.getAttribute('class') || '') + ' ' +
      (svg.getAttribute('data-testid') || '') + ' ' +
      (svg.getAttribute('aria-label') || '') + ' ' +
      (svg.getAttribute('data-icon') || '')).trim();
  }

  function isOverlayPositionedPanel(el) {
    var cur = el;
    for (var d = 0; cur && cur !== document.body && cur !== document.documentElement && d < 5; d++, cur = cur.parentElement) {
      var cs = window.getComputedStyle(cur);
      if (cs.position === 'fixed' || cs.position === 'absolute') {
        var z = parseInt(cs.zIndex, 10);
        if (isFinite(z) && z >= 10) return true;
        if (cs.position === 'fixed') return true;
      }
    }
    return false;
  }

  function findOpenLeftSidebarInfo() {
    var composerRoot = findComposerRoot();
    var raw = null;
    var primaryCandidates = Array.prototype.slice.call(
      document.querySelectorAll('[data-testid="conversation-list-sidebar"], [data-sidebar-scroll-container="true"]')
    );
    for (var p = 0; p < primaryCandidates.length; p++) {
      if (isPanelVisibleOnTop(primaryCandidates[p])) {
        raw = primaryCandidates[p];
        break;
      }
    }

    if (!raw) {
      var fallbacks = Array.prototype.slice.call(
        document.querySelectorAll('aside, [role="complementary"], nav[aria-label*="sidebar" i], nav[aria-label*="conversation" i], [data-testid*="sidebar" i]')
      );
      for (var i = 0; i < fallbacks.length; i++) {
        var cand = fallbacks[i];
        var tag = (cand.tagName || '').toLowerCase();
        if (tag === 'button' || tag === 'a' || tag === 'svg' || cand.getAttribute('role') === 'button') continue;
        if (composerRoot && (cand.contains(composerRoot) || composerRoot.contains(cand))) continue;
        if (!isPanelVisibleOnTop(cand)) continue;
        var cr = cand.getBoundingClientRect();
        if (cr.width >= 120 && cr.height >= 200 && cr.left <= 40 && cr.right < window.innerWidth - 36) {
          raw = cand;
          break;
        }
      }
    }

    if (!raw) return null;

    var baseRect = raw.getBoundingClientRect();
    var container = raw;
    var cur = raw.parentElement;
    for (var depth = 0; cur && cur !== document.body && cur !== document.documentElement && depth < 8; depth++, cur = cur.parentElement) {
      if (composerRoot && cur.contains(composerRoot)) break;
      var r = cur.getBoundingClientRect();
      if (r.width <= 0 || r.height <= 0) break;
      if (r.width > baseRect.width + 64) {
        break;
      }
      container = cur;
      if (cur.tagName === 'ASIDE' || cur.tagName === 'NAV' ||
          cur.getAttribute('role') === 'complementary' ||
          cur.getAttribute('role') === 'navigation' ||
          cur.getAttribute('data-testid') === 'conversation-list-sidebar') {
        break;
      }
    }

    var sRect = container.getBoundingClientRect();
    var scrollContainer = container.matches && container.matches('[data-sidebar-scroll-container="true"]')
      ? container
      : container.querySelector('[data-sidebar-scroll-container="true"]');

    return {
      raw: raw,
      container: container,
      scrollContainer: scrollContainer,
      rect: sRect,
      leavesRightArea: (window.innerWidth - sRect.right) >= 36,
      isOverlayDrawer: isOverlayPositionedPanel(container)
    };
  }

  function findSidebarBackdrop(sidebarContainer, sRect) {
    if (!sRect || (window.innerWidth - sRect.right) < 36) return null;
    var composerRoot = findComposerRoot();
    var probeX = Math.min(window.innerWidth - 8, sRect.right + Math.max(20, (window.innerWidth - sRect.right) * 0.5));
    var probeYs = [
      Math.max(16, Math.min(window.innerHeight - 16, window.innerHeight * 0.5)),
      Math.max(16, Math.min(window.innerHeight - 16, window.innerHeight * 0.25))
    ];
    for (var i = 0; i < probeYs.length; i++) {
      var el = document.elementFromPoint(probeX, probeYs[i]);
      if (!el || el === document.body || el === document.documentElement) continue;
      if (sidebarContainer.contains(el)) continue;
      if (composerRoot && (composerRoot.contains(el) || el.contains(composerRoot))) continue;
      var cur = el;
      for (var d = 0; cur && cur !== document.body && cur !== document.documentElement && d < 3; d++, cur = cur.parentElement) {
        if (sidebarContainer.contains(cur)) break;
        if (composerRoot && (composerRoot.contains(cur) || cur.contains(composerRoot))) break;
        var cls = (typeof cur.className === 'string' ? cur.className : '') + ' ' +
          (cur.getAttribute('data-testid') || '') + ' ' +
          (cur.getAttribute('aria-label') || '');
        var isExplicitBackdrop = cur.hasAttribute('data-base-ui-backdrop') ||
          /\b(backdrop|scrim|overlay|dimmer|drawer[-_]?mask)\b/i.test(cls);
        var cs = window.getComputedStyle(cur);
        var r = cur.getBoundingClientRect();
        var isFixedOrAbsScrim = (cs.position === 'fixed' || cs.position === 'absolute') &&
          r.width >= window.innerWidth * 0.3 &&
          r.height >= window.innerHeight * 0.5 &&
          (cur.textContent || '').trim().length === 0 &&
          cs.pointerEvents !== 'none';
        if (isExplicitBackdrop || isFixedOrAbsScrim) {
          return cur;
        }
      }
    }
    return null;
  }

  function findLeftSidebarCloseAction(info) {
    if (!info) return null;
    var composerRoot = findComposerRoot();
    var sRect = info.rect;
    var allowLooseMatching = info.leavesRightArea || info.isOverlayDrawer;
    var excludedLabelPattern = /\b(new|add|create|plus|delete|remove|trash|send|stop|cancel|settings?|preferences?|refresh|reload|share|review|copy|more|search|filter|sort|attach|upload|voice|record|mic|model|permission|usage|edit|rename|archive|pin|star|thumbs|like|dislike|expand|maximize|account|profile|user|sign\s*out|log\s*out|help|feedback|theme|download|export|notification|workspace|terminal|browser)\b/i;
    var excludedSvgPattern = /(plus|pen|edit|pencil|search|settings|gear|cog|trash|delete|refresh|rotate|share|more|ellipsis|bell|user|log[-_]?out|sun|moon|filter|sliders|sort|folder|home|inbox|help|info|check|copy|download|upload|paperclip|mic|panel[-_]?right)/i;

    var candidates = Array.prototype.slice.call(
      document.querySelectorAll('button, [role="button"]')
    );

    var tier1 = []; // Explicit close/hide/collapse/toggle sidebar/drawer or aria-expanded="true"
    var tier2 = []; // Sidebar/drawer label or panel-left/sidebar SVG icon in header
    var tier3 = []; // Close/dismiss/collapse/menu/chevron-left button when split-view or overlay drawer
    var tier4 = []; // Unlabeled top-left/chat-edge icon button in split-view

    for (var i = 0; i < candidates.length; i++) {
      var el = candidates[i];
      if (composerRoot && composerRoot.contains(el)) continue;
      if (el.disabled || el.getAttribute('aria-disabled') === 'true') continue;
      if (!isElementVisible(el)) continue;
      if (el.getAttribute('aria-haspopup')) continue;

      var cs = window.getComputedStyle(el);
      if (cs.pointerEvents === 'none') continue;

      var rect = el.getBoundingClientRect();
      if (rect.width < 16 || rect.height < 16 || rect.width > 180 || rect.height > 64) continue;

      var inSidebar = info.container.contains(el);
      var inSidebarHeader = inSidebar && rect.top >= sRect.top - 8 && rect.top <= sRect.top + 96;
      var inTopBarNearSidebar = !inSidebar && rect.top >= -4 && rect.top <= 112 &&
        (rect.left <= 96 || (rect.left >= sRect.right - 20 && rect.left <= sRect.right + 140));

      if (!inSidebarHeader && !inTopBarNearSidebar) continue;

      // Never click conversation rows inside the scrollable list body
      if (info.scrollContainer && info.scrollContainer.contains(el) && rect.top > sRect.top + 64) {
        continue;
      }
      // Never click a clear button inside a search input form
      if (el.closest('[role="search"], form')) continue;

      var combined = getButtonLabelText(el);
      var svgMeta = getButtonSvgMeta(el);
      var hasExplicitSidebarWord = /\b(sidebar|side\s*bar|drawer)\b/i.test(combined);

      if (excludedLabelPattern.test(combined) && !hasExplicitSidebarWord) {
        continue;
      }

      var ariaControls = (el.getAttribute('aria-controls') || '').trim();
      var controlsSidebar = !!ariaControls && (
        (info.container.id && ariaControls.indexOf(info.container.id) !== -1) ||
        (info.raw.id && ariaControls.indexOf(info.raw.id) !== -1) ||
        /sidebar|drawer|nav/i.test(ariaControls)
      );
      var isExpandedToggle = el.getAttribute('aria-expanded') === 'true' &&
        (controlsSidebar || /\b(sidebar|side\s*bar|drawer|navigation|nav|menu|conversations?)\b/i.test(combined));

      var entry = { el: el, left: rect.left, top: rect.top, inSidebarHeader: inSidebarHeader };

      // Tier 1: Explicit close/hide/collapse/toggle sidebar/drawer/navigation
      if (/(close|hide|collapse|toggle)\s+(the\s+)?(left\s+)?(sidebar|side\s*bar|drawer|navigation|nav(\s+panel)?|conversation\s+list|conversations?\s+sidebar)/i.test(combined) ||
          /(sidebar|side\s*bar|drawer)[-_ ]?(close|hide|collapse|toggle)/i.test(combined) ||
          isExpandedToggle) {
        tier1.push(entry);
        continue;
      }

      // Tier 2: Sidebar/drawer label or panel-left / sidebar / chevrons-left SVG icon
      if ((hasExplicitSidebarWord && !/\b(open|show|right)\b/i.test(combined)) ||
          (/(panel[-_]?left[-_]?close|panel[-_]?left|sidebar[-_]?close|sidebar|chevrons[-_]?left|arrow[-_]?left[-_]?to[-_]?line)/i.test(svgMeta) &&
           !/panel[-_]?right/i.test(svgMeta))) {
        tier2.push(entry);
        continue;
      }

      if (!allowLooseMatching) continue;

      // Tier 3: Close/dismiss/collapse/hide/menu button in split-view or overlay drawer
      if (inSidebarHeader && rect.top <= sRect.top + 72) {
        if (/\b(close|dismiss|collapse|hide)\b/i.test(combined) ||
            (/(^|[-_\s])(x|close|chevron[-_]?left|arrow[-_]?left)([-_\s]|$)/i.test(svgMeta) &&
             rect.width <= 52 && rect.height <= 52)) {
          tier3.push(entry);
          continue;
        }
      }
      if (inTopBarNearSidebar &&
          (/\b(menu|navigation|nav)\b/i.test(combined) ||
           /(menu|hamburger)/i.test(svgMeta))) {
        tier3.push(entry);
        continue;
      }

      // Tier 4: Unlabeled icon button at top-left of chat header next to sidebar or top-left of sidebar
      if (!combined && el.querySelector('svg') && !excludedSvgPattern.test(svgMeta) &&
          rect.width <= 52 && rect.height <= 52 && rect.top <= 76) {
        var nearChatLeftEdge = inTopBarNearSidebar && rect.left >= sRect.right - 8 && rect.left <= sRect.right + 64;
        var nearSidebarTopLeft = inSidebarHeader && rect.left <= 52;
        if (nearChatLeftEdge || nearSidebarTopLeft) {
          tier4.push(entry);
        }
      }
    }

    function pickBest(list) {
      if (!list.length) return null;
      list.sort(function(a, b) {
        if (Math.abs(a.top - b.top) > 12) return a.top - b.top;
        return a.left - b.left;
      });
      return list[0].el;
    }

    var highConfBtn = pickBest(tier1) || pickBest(tier2) || pickBest(tier3);
    if (highConfBtn) {
      return { type: 'button', el: highConfBtn };
    }

    if (allowLooseMatching) {
      var backdrop = findSidebarBackdrop(info.container, sRect);
      if (backdrop) {
        return { type: 'backdrop', el: backdrop };
      }
    }

    var fallbackBtn = pickBest(tier4);
    if (fallbackBtn) {
      return { type: 'button', el: fallbackBtn };
    }

    return null;
  }

  function findOpenRightSidebarCloseButton() {
    var composerRoot = findComposerRoot();
    var composerRect = null;
    if (composerRoot && isRootActuallyVisible(composerRoot)) {
      composerRect = composerRoot.getBoundingClientRect();
      if (composerRect.width < 10 && composerRoot.parentElement) {
        composerRect = composerRoot.parentElement.getBoundingClientRect();
      }
    }
    var leftSidebar = document.querySelector('[data-testid="conversation-list-sidebar"], [data-sidebar-scroll-container="true"]');

    var panelCandidates = Array.prototype.slice.call(
      document.querySelectorAll(
        'aside, [role="complementary"], [data-testid*="review" i], [data-testid*="right-sidebar" i], [data-testid*="side-panel" i], [data-testid*="changes-panel" i], [data-testid*="artifact-panel" i]'
      )
    );

    var rightPanel = null;
    for (var i = panelCandidates.length - 1; i >= 0; i--) {
      var p = panelCandidates[i];
      var tag = (p.tagName || '').toLowerCase();
      if (tag === 'button' || tag === 'a' || tag === 'svg' || p.getAttribute('role') === 'button') continue;
      if (leftSidebar && (p === leftSidebar || p.contains(leftSidebar) || leftSidebar.contains(p))) continue;
      if (composerRoot && (p.contains(composerRoot) || composerRoot.contains(p))) continue;
      if (!isPanelVisibleOnTop(p)) continue;
      var pr = p.getBoundingClientRect();
      var sitsRightOfComposer = !composerRect || pr.left >= composerRect.right - 16;
      var isRightOverlay = isOverlayPositionedPanel(p);
      if (pr.right >= window.innerWidth - 20 &&
          pr.left >= window.innerWidth * 0.15 &&
          pr.width >= 160 &&
          pr.height >= window.innerHeight * 0.45 &&
          (sitsRightOfComposer || isRightOverlay)) {
        rightPanel = p;
        break;
      }
    }

    if (!rightPanel) return null;

    var panelRect = rightPanel.getBoundingClientRect();
    var buttons = Array.prototype.slice.call(rightPanel.querySelectorAll('button, [role="button"]'));
    for (var j = 0; j < buttons.length; j++) {
      var btn = buttons[j];
      if (btn.disabled || btn.getAttribute('aria-disabled') === 'true') continue;
      if (!isElementVisible(btn)) continue;
      if (btn.getAttribute('aria-haspopup')) continue;
      var br = btn.getBoundingClientRect();
      if (br.width < 16 || br.height < 16 || br.width > 160 || br.height > 56) continue;
      if (br.top < panelRect.top - 8 || br.top > panelRect.top + 80) continue;

      var combined = getButtonLabelText(btn);
      var svgMeta = getButtonSvgMeta(btn);
      if (/\b(close|dismiss|hide|collapse)\b/i.test(combined) ||
          /(panel[-_]?right[-_]?close|panel[-_]?right|(^|[-_\s])(x|close)([-_\s]|$))/i.test(svgMeta)) {
        return btn;
      }
    }
    return null;
  }

  function dismissOpenSidebar() {
    var leftInfo = findOpenLeftSidebarInfo();
    if (leftInfo) {
      var action = findLeftSidebarCloseAction(leftInfo);
      if (action && action.el) {
        var didTrigger = action.type === 'backdrop'
          ? (triggerElementClick(action.el), true)
          : clickElementSafely(action.el);
        if (didTrigger) {
          if (window.innerWidth < 600) {
            sawNarrowCollapsibleSidebar = true;
          }
          scheduleNavigationCheck();
          return 'closeSidebar';
        }
      }
    }

    var rightCloseBtn = findOpenRightSidebarCloseButton();
    if (rightCloseBtn && clickElementSafely(rightCloseBtn)) {
      scheduleNavigationCheck();
      return 'closeRightSidebar';
    }

    return '';
  }

  function findConversationBackButton(suppressSidebarToggleOpen) {
    var composerRoot = findComposerRoot();
    var headerMaxTop = 112;
    var headerMaxBottom = 136;
    var leftMaxX = Math.min(160, Math.max(96, window.innerWidth * 0.42));
    var excludedPattern = /\b(new|add|create|delete|remove|trash|send|stop|cancel|settings?|refresh|reload|share|review|copy|more|search|filter|sort|attach|upload|voice|record|mic|model|permission|usage|edit|rename|archive|pin|star|thumbs|like|dislike|expand|maximize)\b/i;

    var candidates = Array.prototype.slice.call(
      document.querySelectorAll('button, a[href], [role="button"]')
    );

    var tier1 = []; // Explicit "Back" / "Conversations" / "Projects" / "Inbox"
    var tier2 = []; // Top-left "Sidebar" / "Drawer" / "Navigation" / "Menu" toggle
    var tier3 = []; // Top-left button containing a left-arrow / chevron-left / panel-left SVG
    var tier4 = []; // Leftmost unlabeled icon button in the strict top-left corner

    for (var i = 0; i < candidates.length; i++) {
      var el = candidates[i];
      if (composerRoot && composerRoot.contains(el)) continue;
      if (el.disabled || el.getAttribute('aria-disabled') === 'true') continue;
      if (!isElementVisible(el)) continue;

      var cs = window.getComputedStyle(el);
      if (cs.pointerEvents === 'none') continue;

      var rect = el.getBoundingClientRect();
      if (rect.width < 16 || rect.height < 16) continue;
      if (rect.top < -4 || rect.top > headerMaxTop || rect.bottom > headerMaxBottom) continue;
      if (rect.left < -4 || rect.left > leftMaxX) continue;

      var combined = getButtonLabelText(el);
      var hasPopup = !!el.getAttribute('aria-haspopup');

      if (excludedPattern.test(combined) && !/\bback\b/i.test(combined)) {
        continue;
      }

      if (suppressSidebarToggleOpen && /\b(sidebar|side\s*bar|drawer|menu|navigation|nav)\b/i.test(combined) && !/\bback\b/i.test(combined)) {
        continue;
      }

      var entry = { el: el, left: rect.left, top: rect.top };

      // Tier 1: Explicit Back / Return to conversations / Projects button
      if (/\bback\b/i.test(combined) ||
          (!suppressSidebarToggleOpen && !hasPopup && (
            /\b(all\s+)?conversations?\b/i.test(combined) ||
            /\b(all\s+)?projects?\b/i.test(combined) ||
            /\binbox\b/i.test(combined)
          ))) {
        tier1.push(entry);
        continue;
      }

      if (hasPopup) continue;

      // Tier 2: Top-left sidebar / drawer / menu button (opens conversation list when hidden on mobile)
      if (!suppressSidebarToggleOpen && rect.left <= 96 && /\b(sidebar|drawer|navigation|nav|menu)\b/i.test(combined)) {
        tier2.push(entry);
        continue;
      }

      // Tier 3 & 4: Top-left icon button with SVG clues
      if (rect.left <= 72 && rect.top <= 88 && rect.height <= 64) {
        var svg = el.querySelector('svg');
        if (svg) {
          var svgCls = getButtonSvgMeta(el);
          var svgPattern = suppressSidebarToggleOpen
            ? /(arrow[-_]?left|chevron[-_]?left|back)/i
            : /(arrow[-_]?left|chevron[-_]?left|panel[-_]?left|sidebar|back|menu|hamburger)/i;
          if (rect.width <= Math.min(220, window.innerWidth * 0.6) && svgPattern.test(svgCls)) {
            tier3.push(entry);
            continue;
          }
          if (!suppressSidebarToggleOpen && composerRoot && !combined && rect.left <= 48 && rect.top <= 76 && rect.width <= 60) {
            tier4.push(entry);
          }
        }
      }
    }

    function pickTopLeft(list) {
      if (!list.length) return null;
      list.sort(function(a, b) {
        if (Math.abs(a.left - b.left) > 8) return a.left - b.left;
        return a.top - b.top;
      });
      return list[0].el;
    }

    return pickTopLeft(tier1) || pickTopLeft(tier2) || pickTopLeft(tier3) || pickTopLeft(tier4);
  }

  function handleNavigateBack(requestId) {
    if (dismissOpenWebOverlay()) {
      postToNative({
        type: 'navigateBackResult',
        requestId: requestId || '',
        handled: true,
        onConversationList: false,
        action: 'dismissOverlay'
      });
      return;
    }

    var sidebarAction = dismissOpenSidebar();
    if (sidebarAction) {
      postToNative({
        type: 'navigateBackResult',
        requestId: requestId || '',
        handled: true,
        onConversationList: false,
        action: sidebarAction
      });
      return;
    }

    if (isConversationListVisible()) {
      postToNative({
        type: 'navigateBackResult',
        requestId: requestId || '',
        handled: false,
        onConversationList: true,
        action: 'onList'
      });
      return;
    }

    var isWideLayout = !!(config.isTablet || config.isDesktopMode || window.innerWidth >= 600);
    var suppressSidebarToggleOpen = isWideLayout || sawNarrowCollapsibleSidebar;
    var backBtn = findConversationBackButton(suppressSidebarToggleOpen);
    if (backBtn && clickElementSafely(backBtn)) {
      markUserNavigation();
      scheduleNavigationCheck();
      postToNative({
        type: 'navigateBackResult',
        requestId: requestId || '',
        handled: true,
        onConversationList: false,
        action: 'clickedBack'
      });
      return;
    }

    postToNative({
      type: 'navigateBackResult',
      requestId: requestId || '',
      handled: false,
      onConversationList: false,
      action: 'none'
    });
  }

  // 9. Handle commands from Kotlin
  function handleNativeMessage(raw) {
    var cmd;
    try { cmd = JSON.parse(raw); } catch (e) { return; }
    if (!cmd || !cmd.type) return;

    switch (cmd.type) {
      case 'config':
        if (typeof cmd.nativeComposerEnabled === 'boolean') config.nativeComposerEnabled = cmd.nativeComposerEnabled;
        if (typeof cmd.showVoiceButton === 'boolean') config.showVoiceButton = cmd.showVoiceButton;
        if (typeof cmd.isTablet === 'boolean') config.isTablet = cmd.isTablet;
        if (typeof cmd.isDesktopMode === 'boolean') config.isDesktopMode = cmd.isDesktopMode;
        if (typeof cmd.enhancedWebComposer === 'boolean') config.enhancedWebComposer = cmd.enhancedWebComposer;
        if (typeof cmd.composerSpacerPx === 'number') config.composerSpacerPx = cmd.composerSpacerPx;
        ensureStyles();
        resetHorizontalDrift();
        reportComposerState(true);
        break;

      case 'send':
        sendToLexical(cmd.text || '').then(function(res) {
          postToNative({ type: 'sendResult', ok: !!res.ok, error: res.error || '' });
        });
        break;

      case 'stop': {
        var stopBtn = findStopButton();
        if (stopBtn) triggerElementClick(stopBtn);
        setTimeout(function() { reportComposerState(true); }, 150);
        break;
      }

      case 'getModels':
        scrapeModels();
        break;

      case 'selectModel':
        selectModel(cmd.fullText, cmd.name, cmd.subFullText, cmd.subName);
        break;

      case 'getUsage':
        scrapeUsage();
        break;

      case 'openUsage':
        openUsage();
        break;

      case 'getPermissions':
        scrapePermissions();
        break;

      case 'selectPermission':
        selectPermission(cmd.label);
        break;

      case 'attachBatchStart':
        if (cmd.batchId) {
          pendingAttachBatches[cmd.batchId] = { files: [] };
        }
        break;

      case 'attachFileStart':
        if (cmd.batchId && pendingAttachBatches[cmd.batchId]) {
          pendingAttachBatches[cmd.batchId].files[cmd.index] = {
            name: cmd.name || 'file',
            mimeType: cmd.mimeType || 'application/octet-stream',
            chunks: []
          };
        }
        break;

      case 'attachFileChunk':
        if (cmd.batchId && pendingAttachBatches[cmd.batchId] && pendingAttachBatches[cmd.batchId].files[cmd.index]) {
          pendingAttachBatches[cmd.batchId].files[cmd.index].chunks.push(cmd.data || '');
        }
        break;

      case 'attachBatchCommit':
        if (cmd.batchId) {
          commitAttachedFiles(cmd.batchId);
        }
        break;

      case 'clearAttachments':
        clearWebAttachments();
        break;

      case 'triggerAttach': {
        var fileInput = findFileInput();
        if (fileInput) {
          fileInput.click();
        } else {
          var addBtn = document.querySelector('button[aria-label="Add context"]');
          if (addBtn) triggerElementClick(addBtn);
        }
        break;
      }

      case 'triggerVoice': {
        var voiceBtn = findVoiceButton();
        if (voiceBtn) triggerElementClick(voiceBtn);
        break;
      }

      case 'dispatchEscape':
        dispatchEscape();
        scheduleNavigationCheck();
        break;

      case 'navigateBack':
        handleNavigateBack(cmd.requestId);
        break;

      case 'refreshState':
        ensureStyles();
        reportComposerState(true);
        break;

      case 'setDraft':
        setLexicalDraft(cmd.text || '', !!cmd.focus);
        break;

      case 'getDraft':
        reportWebDraft(true);
        break;

      case 'getSlashCommands':
        scrapeSlashCommands(cmd.query || '');
        break;
    }
  }

  // 10. Bootstrap
  function bootstrap() {
    ensureStyles();
    installFocusGuard();
    installScrollTracker();

    // Zero-DOM-mutation-overhead watchdog: never attach a document.body subtree MutationObserver
    // or ResizeObserver (which fire thousands of times while React hydrates long conversations).
    // Detailed attribute/subtree watching is scoped strictly to [data-testid="agent-input-box"].
    setInterval(function() {
      var hrefChanged = window.location.href !== lastKnownHref;
      var rootDetached = !observedComposerRoot || !document.contains(observedComposerRoot);
      var currentRoot = findComposerRoot();
      var rootChanged = currentRoot !== observedComposerRoot;
      var bodyMissingNative = config.nativeComposerEnabled && lastReportedHasComposer &&
        document.body && !document.body.classList.contains('agy-native-composer-active');
      if (!hrefChanged && !rootDetached && !rootChanged && !bodyMissingNative) return;
      if (rootDetached) observedComposerRoot = null;
      if (currentRoot) {
        attachComposerObserver(currentRoot);
        reportComposerState(false);
      } else if (hrefChanged || lastReportedHasComposer) {
        reportComposerState(false);
      }
    }, 500);

    document.addEventListener('transitionend', function(e) {
      var prop = e && e.propertyName;
      if (prop === 'transform' || prop === 'width' || prop === 'left' || prop === 'margin-left') {
        scheduleStateReport();
      }
    }, true);
    document.addEventListener('click', function(e) {
      if (!e || !e.isTrusted) return;
      var target = e.target;
      var composerRoot = findComposerRoot();
      if (!composerRoot || !target || !composerRoot.contains(target)) {
        markUserNavigation();
      }
      scheduleNavigationCheck();
    }, true);
    document.addEventListener('keydown', function(e) {
      if (!e || !e.isTrusted) return;
      if (e.key === 'Enter' || e.key === ' ') {
        var target = e.target;
        var composerRoot = findComposerRoot();
        if (!composerRoot || !target || !composerRoot.contains(target)) {
          markUserNavigation();
        }
      }
    }, true);
    document.addEventListener('input', function(e) {
      if (!config.nativeComposerEnabled && !isSyncingDraft && e.target && e.target.closest && e.target.closest('[data-lexical-editor="true"]')) {
        scheduleWebDraftReport();
      }
    }, true);
    document.addEventListener('paste', function(e) {
      if (!config.nativeComposerEnabled && !isSyncingDraft && e.target && e.target.closest && e.target.closest('[data-lexical-editor="true"]')) {
        scheduleWebDraftReport();
      }
    }, true);
    document.addEventListener('cut', function(e) {
      if (!config.nativeComposerEnabled && !isSyncingDraft && e.target && e.target.closest && e.target.closest('[data-lexical-editor="true"]')) {
        scheduleWebDraftReport();
      }
    }, true);
    document.addEventListener('keyup', function(e) {
      if (!config.nativeComposerEnabled && !isSyncingDraft && e.target && e.target.closest && e.target.closest('[data-lexical-editor="true"]')) {
        scheduleWebDraftReport();
      }
    }, true);
    window.addEventListener('resize', scheduleStateReport);
    window.addEventListener('popstate', function() {
      markUserNavigation();
      scheduleNavigationCheck();
    });
    window.addEventListener('hashchange', function() {
      markUserNavigation();
      scheduleNavigationCheck();
    });

    // Report SPA navigation changes immediately (conversation switching / back navigation)
    try {
      var origPush = history.pushState;
      if (typeof origPush === 'function') {
        history.pushState = function() {
          var res = origPush.apply(this, arguments);
          scheduleNavigationCheck();
          return res;
        };
      }
      var origReplace = history.replaceState;
      if (typeof origReplace === 'function') {
        history.replaceState = function() {
          var res = origReplace.apply(this, arguments);
          scheduleNavigationCheck();
          return res;
        };
      }
    } catch (e) {}

    var initialRoot = findComposerRoot();
    if (initialRoot) attachComposerObserver(initialRoot);
    reportComposerState(true);
  }

  var bridge = window[BRIDGE_NAME];
  if (bridge) {
    bridge.onmessage = function(event) {
      handleNativeMessage(event && event.data);
    };
  }
  postToNative({ type: 'ready' });

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', bootstrap, { once: true });
  } else {
    bootstrap();
  }
  window.addEventListener('load', function() {
    ensureStyles();
    reportComposerState(true);
  }, { once: true });
})();
    """.trimIndent()
}

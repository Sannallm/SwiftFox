/*
 * SwiftFox Bridge 内容脚本：运行在页面上下文，提供
 * 控制台采集、登录表单识别/填充、页面元信息、整页翻译与 Blob 下载。
 */
(function () {
  'use strict';
  if (window.__swiftfoxContent) return;
  window.__swiftfoxContent = true;

  // 仅在实际网页上工作，跳过新标签页 / PDF / about 等特权页面
  if (!/^https?:/i.test(location.href)) return;

  function send(msg) {
    try {
      var p = browser.runtime.sendMessage(msg);
      if (p && p.catch) p.catch(function () {});
    } catch (e) {
    }
  }

  function host() {
    try {
      return location.hostname.replace(/^www\./, '');
    } catch (e) {
      return '';
    }
  }

  function clip(text, max) {
    var s = String(text == null ? '' : text);
    return s.length > max ? s.slice(0, max) : s;
  }

  // ---------- 控制台 ----------
  try {
    ['log', 'info', 'warn', 'error', 'debug'].forEach(function (level) {
      var orig = console[level];
      console[level] = function () {
        try {
          var parts = [];
          for (var i = 0; i < arguments.length; i++) {
            var a = arguments[i];
            if (a instanceof Error) parts.push(a.message);
            else if (typeof a === 'object') {
              try {
                parts.push(JSON.stringify(a));
              } catch (e) {
                parts.push(String(a));
              }
            } else {
              parts.push(String(a));
            }
          }
          send({ type: 'console', level: level, message: clip(parts.join(' '), 4000), url: location.href });
        } catch (e) {
        }
        if (orig) return orig.apply(console, arguments);
        return undefined;
      };
    });
    window.addEventListener('error', function (ev) {
      send({
        type: 'console',
        level: 'error',
        message: (ev.message || 'Error') + ' @' + (ev.filename || '') + ':' + (ev.lineno || 0),
        url: location.href
      });
    }, true);
    window.addEventListener('unhandledrejection', function (ev) {
      try {
        var r = ev.reason;
        send({
          type: 'console',
          level: 'error',
          message: 'Unhandled rejection: ' + (r && r.message ? r.message : r),
          url: location.href
        });
      } catch (e) {
      }
    });
  } catch (e) {
  }

  send({ type: 'hello', title: document.title || '', url: location.href });

  // ---------- 登录表单 ----------
  function findForms() {
    var result = [];
    var forms = Array.prototype.slice.call(document.forms || []);
    forms.forEach(function (f) {
      var pwd = f.querySelector('input[type=password]');
      if (!pwd) return;
      var user = f.querySelector('input[autocomplete=username], input[type=email], input[type=text], input[type=tel], input[name*=user i], input[id*=user i], input[name*=email i], input[id*=email i]');
      result.push({ form: f, pwd: pwd, user: user });
    });
    if (!result.length) {
      var pwd2 = document.querySelector('input[type=password]');
      if (pwd2) {
        var scope = pwd2.form || document;
        var user2 = scope.querySelector('input[autocomplete=username], input[type=email], input[type=text], input[type=tel]');
        result.push({ form: pwd2.form, pwd: pwd2, user: user2 });
      }
    }
    return result;
  }

  var lastSent = '';
  function report(f) {
    try {
      var u = f.user ? f.user.value : '';
      var p = f.pwd ? f.pwd.value : '';
      if (!p || !p.trim()) return;
      var sig = host() + '|' + (f.form ? (f.form.action || location.href) : location.href) + '|' + u + '|' + p;
      if (sig === lastSent) return;
      lastSent = sig;
      send({
        type: 'loginForm',
        domain: host(),
        username: u,
        password: p,
        url: location.href
      });
    } catch (e) {
    }
  }

  document.addEventListener('submit', function (e) {
    setTimeout(function () {
      findForms().forEach(function (f) {
        if (f.form === e.target || (e.target && e.target.querySelector &&
            e.target.querySelector('input[type=password]') === f.pwd)) {
          report(f);
        }
      });
    }, 400);
  }, true);

  document.addEventListener('click', function (e) {
    var t = e.target;
    if (!t || !t.closest) return;
    var btn = t.closest('button, input[type=submit], [role=button]');
    if (!btn) return;
    setTimeout(function () {
      findForms().forEach(function (f) {
        if (f.form && f.form.contains(btn)) report(f);
      });
    }, 520);
  }, true);

  function setValue(el, val) {
    if (!el) return;
    try {
      var d = Object.getOwnPropertyDescriptor(el.constructor.prototype, 'value');
      if (d && d.set) d.set.call(el, val);
      else el.value = val;
    } catch (e) {
      el.value = val;
    }
    ['input', 'change', 'blur'].forEach(function (n) {
      try {
        el.dispatchEvent(new Event(n, { bubbles: true }));
      } catch (e) {
      }
    });
  }

  // ---------- Blob / data 下载 ----------
  document.addEventListener('click', function (e) {
    var a = e.target && e.target.closest ? e.target.closest('a[download]') : null;
    if (!a) return;
    var href = a.href || '';
    if (href.indexOf('blob:') !== 0 && href.indexOf('data:') !== 0) return;
    e.preventDefault();
    fetch(href).then(function (r) {
      return r.blob();
    }).then(function (b) {
      if (b.size > 8 * 1024 * 1024) {
        location.href = href;
        return;
      }
      var fr = new FileReader();
      fr.onload = function () {
        var s = String(fr.result);
        var idx = s.indexOf(',');
        var b64 = idx >= 0 ? s.slice(idx + 1) : '';
        send({
          type: 'blob',
          name: a.download || 'download',
          mime: b.type || 'application/octet-stream',
          data: b64,
          url: location.href
        });
      };
      fr.readAsDataURL(b);
    }).catch(function () {
      location.href = href;
    });
  }, true);

  // ---------- 页面元信息 ----------
  function pageMeta() {
    var text = document.body ? (document.body.innerText || '') : '';
    return {
      domain: host(),
      title: document.title || '',
      hasPasswordForm: findForms().length > 0,
      hasDownload: /下载|download|立即安装|install now|apk|\.exe|\.dmg/i.test(text),
      hasLogin: /登录|登陆|sign in|log in|register|注册/i.test(text),
      textSample: clip(text.replace(/\s+/g, ' '), 800)
    };
  }

  // ---------- 翻译 ----------
  var sft = null;

  function collectTexts() {
    var nodes = [];
    var texts = [];
    var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, {
      acceptNode: function (n) {
        var p = n.parentNode;
        if (!p) return NodeFilter.FILTER_REJECT;
        var tag = p.nodeName;
        if (/^(SCRIPT|STYLE|NOSCRIPT|TEXTAREA|CODE|PRE|SVG|IFRAME|CANVAS|INPUT|SELECT|OPTION)$/.test(tag)) {
          return NodeFilter.FILTER_REJECT;
        }
        var s = n.nodeValue;
        if (!s || !s.trim() || s.trim().length < 2) return NodeFilter.FILTER_REJECT;
        if (p.closest && p.closest('[translate=no], .notranslate, .sf-no-translate')) return NodeFilter.FILTER_REJECT;
        try {
          var r = p.getBoundingClientRect();
          if (r.width === 0 || r.height === 0) return NodeFilter.FILTER_REJECT;
        } catch (e) {
        }
        return NodeFilter.FILTER_ACCEPT;
      }
    });
    var n;
    while ((n = walker.nextNode()) && nodes.length < 320) {
      nodes.push(n);
      texts.push(n.nodeValue.trim());
    }
    if (!nodes.length) return null;
    return { nodes: nodes, texts: texts, originals: nodes.map(function (x) { return x.nodeValue; }) };
  }

  function handle(msg) {
    switch (msg.cmd) {
      case 'eval':
        try {
          return String(eval(msg.code));
        } catch (e) {
          return 'Error: ' + (e && e.message ? e.message : e);
        }
      case 'hasLogin':
        return findForms().length > 0;
      case 'meta':
        return pageMeta();
      case 'fill': {
        var list = findForms();
        if (!list.length) return false;
        var f = list[0];
        setValue(f.user, msg.username || '');
        setValue(f.pwd, msg.password || '');
        setTimeout(function () {
          try {
            var btn = f.form ? f.form.querySelector('button[type=submit], input[type=submit]') : null;
            if (btn) btn.click();
            else if (f.form) {
              if (f.form.requestSubmit) f.form.requestSubmit();
              else f.form.submit();
            }
          } catch (e) {
          }
        }, 260);
        return true;
      }
      case 'translateCollect': {
        sft = collectTexts();
        return sft ? sft.texts.length : 0;
      }
      case 'translateTexts':
        return sft ? sft.texts : [];
      case 'translateApply': {
        if (!sft) return false;
        var arr = msg.items || [];
        if (!arr.length) return false;
        for (var i = 0; i < sft.nodes.length && i < arr.length; i++) {
          var node = sft.nodes[i];
          var orig = sft.originals[i];
          var translated = arr[i];
          if (!translated) continue;
          var lead = (orig.match(/^\s+/) || [''])[0];
          var tail = (orig.match(/\s+$/) || [''])[0];
          node.nodeValue = lead + translated + tail;
        }
        return true;
      }
      case 'translateRestore': {
        if (!sft) return false;
        for (var j = 0; j < sft.nodes.length; j++) {
          try {
            sft.nodes[j].nodeValue = sft.originals[j];
          } catch (e) {
          }
        }
        sft = null;
        return true;
      }
      default:
        return null;
    }
  }

  browser.runtime.onMessage.addListener(function (msg, sender, sendResponse) {
    var value;
    try {
      value = handle(msg || {});
    } catch (e) {
      sendResponse({ ok: false, error: String(e) });
      return false;
    }
    sendResponse({ ok: true, value: value });
    return false;
  });
})();

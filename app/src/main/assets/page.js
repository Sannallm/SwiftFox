(function () {
  if (window.__swiftfoxPage) return;
  window.__swiftfoxPage = true;

  function host() {
    try { return location.hostname.replace(/^www\./, ''); } catch (e) { return ''; }
  }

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
      var pwd = document.querySelector('input[type=password]');
      if (pwd) {
        var scope = pwd.form || document;
        var user = scope.querySelector('input[autocomplete=username], input[type=email], input[type=text], input[type=tel]');
        result.push({ form: pwd.form, pwd: pwd, user: user });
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
      if (window.SwiftFoxNative && SwiftFoxNative.onLoginForm) {
        SwiftFoxNative.onLoginForm(JSON.stringify({
          domain: host(),
          username: u,
          password: p,
          url: location.href
        }));
      }
    } catch (e) {}
  }

  document.addEventListener('submit', function (e) {
    setTimeout(function () {
      findForms().forEach(function (f) {
        if (f.form === e.target || (e.target && e.target.querySelector && e.target.querySelector('input[type=password]') === f.pwd)) {
          report(f);
        }
      });
    }, 450);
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
    }, 550);
  }, true);

  function setValue(el, val) {
    if (!el) return;
    try {
      var d = Object.getOwnPropertyDescriptor(el.constructor.prototype, 'value');
      if (d && d.set) d.set.call(el, val); else el.value = val;
    } catch (e) { el.value = val; }
    ['input', 'change', 'blur'].forEach(function (n) {
      try { el.dispatchEvent(new Event(n, { bubbles: true })); } catch (e) {}
    });
  }

  window.__swiftfoxFill = function (username, password) {
    var list = findForms();
    if (!list.length) return false;
    var f = list[0];
    setValue(f.user, username);
    setValue(f.pwd, password);
    setTimeout(function () {
      try {
        var btn = f.form ? f.form.querySelector('button[type=submit], input[type=submit]') : null;
        if (btn) btn.click();
        else if (f.form) { if (f.form.requestSubmit) f.form.requestSubmit(); else f.form.submit(); }
        else if (f.pwd) f.pwd.form && f.pwd.form.submit();
      } catch (e) {}
    }, 260);
    return true;
  };

  window.__swiftfoxHasLoginForm = function () {
    return findForms().length > 0;
  };

  try {
    var bodyText = document.body ? (document.body.innerText || '') : '';
    var meta = {
      domain: host(),
      title: document.title || '',
      hasPasswordForm: findForms().length > 0,
      hasDownload: /下载|download|立即安装|install now|apk|\.exe|\.dmg/i.test(bodyText),
      hasLogin: /登录|登陆|sign in|log in|register|注册/i.test(bodyText),
      textSample: bodyText.replace(/\s+/g, ' ').slice(0, 800)
    };
    if (window.SwiftFoxNative && SwiftFoxNative.onPageMeta) {
      SwiftFoxNative.onPageMeta(JSON.stringify(meta));
    }
  } catch (e) {}

  document.addEventListener('click', function (e) {
    var a = e.target && e.target.closest ? e.target.closest('a[download]') : null;
    if (!a) return;
    var href = a.href || '';
    if (href.indexOf('blob:') !== 0 && href.indexOf('data:') !== 0) return;
    e.preventDefault();
    fetch(href).then(function (r) { return r.blob(); }).then(function (b) {
      if (b.size > 48 * 1024 * 1024) { location.href = href; return; }
      var fr = new FileReader();
      fr.onload = function () {
        var s = String(fr.result);
        var idx = s.indexOf(',');
        var b64 = idx >= 0 ? s.slice(idx + 1) : '';
        try {
          if (window.SwiftFoxNative && SwiftFoxNative.onBlobDownload) {
            SwiftFoxNative.onBlobDownload(a.download || 'download', b.type || 'application/octet-stream', b64);
          }
        } catch (err) {}
      };
      fr.readAsDataURL(b);
    }).catch(function () { location.href = href; });
  }, true);

  window.__swiftfoxTranslate = function () {
    if (window.__sft) return 'already';
    var nodes = [];
    var texts = [];
    var walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, {
      acceptNode: function (n) {
        var p = n.parentNode;
        if (!p) return NodeFilter.FILTER_REJECT;
        var tag = p.nodeName;
        if (/^(SCRIPT|STYLE|NOSCRIPT|TEXTAREA|CODE|PRE|SVG|IFRAME|CANVAS|INPUT|SELECT|OPTION)$/.test(tag)) return NodeFilter.FILTER_REJECT;
        var s = n.nodeValue;
        if (!s || !s.trim() || s.trim().length < 2) return NodeFilter.FILTER_REJECT;
        if (p.closest && p.closest('[translate=no], .notranslate, .sf-no-translate')) return NodeFilter.FILTER_REJECT;
        try {
          var r = p.getBoundingClientRect();
          if (r.width === 0 || r.height === 0) return NodeFilter.FILTER_REJECT;
        } catch (e) {}
        return NodeFilter.FILTER_ACCEPT;
      }
    });
    var n;
    while ((n = walker.nextNode()) && nodes.length < 320) {
      nodes.push(n);
      texts.push(n.nodeValue.trim());
    }
    if (!nodes.length) return 'empty';
    window.__sft = { nodes: nodes, originals: nodes.map(function (x) { return x.nodeValue; }) };
    try {
      if (window.SwiftFoxNative && SwiftFoxNative.onTranslateTexts) {
        SwiftFoxNative.onTranslateTexts(JSON.stringify(texts));
      }
    } catch (e) {}
    return String(nodes.length);
  };

  window.__swiftfoxApply = function (json) {
    if (!window.__sft) return false;
    var arr;
    try { arr = typeof json === 'string' ? JSON.parse(json) : json; } catch (e) { return false; }
    if (!arr || !arr.length) return false;
    for (var i = 0; i < window.__sft.nodes.length && i < arr.length; i++) {
      var node = window.__sft.nodes[i];
      var orig = window.__sft.originals[i];
      var translated = arr[i];
      if (!translated) continue;
      var lead = (orig.match(/^\s+/) || [''])[0];
      var tail = (orig.match(/\s+$/) || [''])[0];
      node.nodeValue = lead + translated + tail;
    }
    return true;
  };

  window.__swiftfoxRestore = function () {
    if (!window.__sft) return false;
    for (var i = 0; i < window.__sft.nodes.length; i++) {
      try { window.__sft.nodes[i].nodeValue = window.__sft.originals[i]; } catch (e) {}
    }
    window.__sft = null;
    return true;
  };
})();

(function () {
  if (window.__swiftfoxBridge) return;
  window.__swiftfoxBridge = true;
  function post(level, msg) {
    try {
      if (window.SwiftFoxNative && SwiftFoxNative.onConsole) {
        SwiftFoxNative.onConsole(String(level), String(msg));
      }
    } catch (e) {}
  }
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
              try { parts.push(JSON.stringify(a)); } catch (e) { parts.push(String(a)); }
            } else parts.push(String(a));
          }
          post(level, parts.join(' '));
        } catch (e) {}
        if (orig) return orig.apply(console, arguments);
      };
    });
    window.addEventListener('error', function (ev) {
      post('error', (ev.message || 'Error') + ' @' + (ev.filename || '') + ':' + (ev.lineno || 0));
    }, true);
    window.addEventListener('unhandledrejection', function (ev) {
      try { post('error', 'Unhandled rejection: ' + (ev.reason && ev.reason.message ? ev.reason.message : ev.reason)); } catch (e) {}
    });
  } catch (e) {}
})();

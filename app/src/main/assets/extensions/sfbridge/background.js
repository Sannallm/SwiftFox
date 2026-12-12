/*
 * SwiftFox Bridge 背景页：
 * GeckoView 的 Android 端不支持 connectNative 端口，因此改用
 * sendNativeMessage 双向通信：App 指令由这里轮询取回，页面事件即时上报。
 */
'use strict';

var tabByUrl = Object.create(null);

function nativeSend(msg) {
  try {
    return browser.runtime.sendNativeMessage('swiftfox', msg).catch(function () {
      return null;
    });
  } catch (e) {
    return Promise.resolve(null);
  }
}

function pollLoop() {
  var finished = false;

  function next() {
    if (finished) return;
    finished = true;
    setTimeout(pollLoop, 140);
  }

  try {
    var p = nativeSend({ type: 'poll' });
    if (p && p.then) {
      p.then(function (res) {
        if (res && res.cmd) {
          runCommand(res);
        }
      }).catch(function () {
      }).then(next);
    } else {
      next();
    }
  } catch (e) {
    next();
  }
  // 安全超时：即使底层消息悬挂，也继续轮询
  setTimeout(next, 1500);
}

setTimeout(pollLoop, 200);

/* 内容脚本事件 → App */
browser.runtime.onMessage.addListener(function (msg, sender, sendResponse) {
  try {
    var tab = sender && sender.tab ? sender.tab : null;
    if (tab && tab.url) tabByUrl[tab.url] = tab.id;
    if (!msg || !msg.type || msg.type === 'hello') return;
    var event = {
      type: 'event',
      kind: msg.type,
      url: (tab && tab.url) || msg.url || ''
    };
    Object.keys(msg).forEach(function (k) {
      if (k !== 'type') event[k] = msg[k];
    });
    nativeSend(event);
  } catch (e) {
  }
});

function findTab(url, cb) {
  if (tabByUrl[url] != null) {
    cb(tabByUrl[url]);
    return;
  }
  browser.tabs.query({}).then(function (tabs) {
    var found = null;
    for (var i = 0; i < tabs.length; i++) {
      if (tabs[i].url === url) {
        found = tabs[i].id;
        tabByUrl[url] = found;
        break;
      }
    }
    cb(found);
  }).catch(function () {
    cb(null);
  });
}

function runCommand(msg) {
  var reqId = msg.reqId;

  function reply(ok, value, error) {
    nativeSend({ type: 'reply', reqId: reqId, ok: ok, value: value, error: error });
  }

  if (msg.cmd === 'ping') {
    reply(true, 'pong');
    return;
  }

  findTab(msg.url || '', function (tabId) {
    if (tabId == null) {
      reply(false, null, 'tab-not-ready');
      return;
    }
    if (msg.cmd === 'eruda') {
      browser.tabs.executeScript(tabId, { file: '/eruda.min.js' }).then(function () {
        return browser.tabs.executeScript(tabId, {
          code: 'try{eruda.init({useShadowDom:true});eruda.show();true}catch(e){false}'
        });
      }).then(function () {
        reply(true, true);
      }).catch(function (e) {
        reply(false, null, String(e));
      });
      return;
    }
    browser.tabs.sendMessage(tabId, msg).then(function (res) {
      if (res && res.ok) reply(true, res.value);
      else reply(false, null, (res && res.error) || 'failed');
    }).catch(function (e) {
      reply(false, null, String(e));
    });
  });
}

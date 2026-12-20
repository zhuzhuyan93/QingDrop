// Regression for the desktop reporting "connected" on a loopback-only network.
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { readFileSync } = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const source = readFileSync(path.join(__dirname, '../ui/app.js'), 'utf8');
function statusText(desktop, reachable = true) {
  const element = { lastElementChild: {} };
  const context = { window: { desktopConnection: desktop }, $: () => element };
  const status = source.slice(source.indexOf('function status('), source.indexOf('function icon('));
  vm.runInNewContext(status, context);
  context.status(reachable, reachable ? '已连接' : '连接中断');
  return element.lastElementChild.textContent;
}
test('A local file refresh cannot imply LAN sharing is enabled', () => {
  assert.equal(statusText({ pending: true, online: true }), '待确认 Wi-Fi');
  assert.equal(statusText({ pending: true, online: false }), '仅本机可用');
  assert.equal(statusText({ pending: false, online: true }), '共享已开启');
  assert.equal(statusText({ pending: false, online: true }, false), '连接中断');
  assert.equal(statusText(null), '已连接');
});

test('Background polls yield to active transfers and resume when idle', async () => {
  const script = source.slice(source.indexOf('async function poll()'), source.indexOf("$('filesTab').onclick"));
  let reads = 0;
  const context = {
    state: { logged: true, uploading: false, polling: false },
    document: { hidden: false },
    window: { qingDropDownloading: true },
    refreshFiles: async () => reads++,
    refreshText: async () => reads++,
  };
  vm.runInNewContext(script, context);
  await context.poll();
  context.window.qingDropDownloading = false;
  context.state.uploading = true;
  await context.poll();
  assert.equal(reads, 0);
  context.state.uploading = false;
  await context.poll();
  assert.equal(reads, 2);
  assert.equal(context.state.polling, false);
});

'use strict';
(() => {
  let connection = null,
    enabled = false,
    returnFocus = null;
  const dialog = document.getElementById('connectionDialog');
  const post = (message) => window.chrome?.webview?.postMessage(message);
  const error = (text) => {
    $('settingsError').textContent = text;
    $('settingsError').hidden = !text;
  };
  function updateChoice() {
    const required = $('requirePassword').checked;
    $('passwordSetting').hidden = !required;
    $('accessHelp').textContent = required
      ? ''
      : '关闭后，同一 Wi-Fi 上的设备无需密码即可读写文件和文本。';
    $('accessHelp').hidden = required;
  }
  if (window.WiFiNative || window.matchMedia('(pointer: coarse)').matches) {
    $('uploadHint').textContent = '可以一次选择多张照片或多个文件';
  }
  if (typeof window.WiFiNative?.connectionSettings === 'function') {
    $('mobileSettings').hidden = false;
    $('mobileSettings').onclick = () => window.WiFiNative.connectionSettings();
  }
  if (/Android/i.test(navigator.userAgent) && !window.WiFiNative && location.protocol === 'http:') {
    $('openApp').href = 'wifishare://connect?server=' + encodeURIComponent(location.origin);
    $('openApp').hidden = false;
  }
  function close() {
    dialog.close();
    returnFocus?.focus();
  }
  window.desktopReady = () => {
    if (enabled) return;
    enabled = true;
    $('desktopToolbar').hidden = false;
    $('openFolder').onclick = () => post({ type: 'open-folder' });
    $('connectPhone').onclick = () => post({ type: 'connection-settings' });
    $('enableShare').onclick = $('connectPhone').onclick;
    $('closeConnection').onclick = close;
    $('requirePassword').onchange = updateChoice;
    $('copyAddress').onclick = () =>
      connection?.address && post({ type: 'copy', text: connection.address });
    $('saveConnection').onclick = () => {
      if (state.uploading || state.sending) {
        error('正在传输，请完成后再修改连接设置。');
        return;
      }
      const password = $('connectionPassword').value.trim(),
        required = $('requirePassword').checked;
      if (
        required &&
        (password.length < 4 || password.length > 32 || /[\x00-\x1f\x7f]/.test(password))
      ) {
        error('密码请设置为 4–32 个字符。');
        $('connectionPassword').focus();
        return;
      }
      error('');
      $('saveConnection').disabled = true;
      $('saveConnection').textContent = '正在应用…';
      post({
        type: 'save-settings',
        networkKey: connection.networkKey,
        requirePassword: required,
        password,
      });
    };
    window.chrome.webview.addEventListener('message', (event) => {
      const data = event.data;
      if (data.type === 'remote-activity') {
        window.recentDevice = data.active;
        if (state.logged) status(true, '已连接');
        return;
      }
      if (data.type === 'settings-error') {
        if (!dialog.open) toast(data.text);
        error(data.text);
        $('saveConnection').disabled = false;
        $('saveConnection').textContent = connection?.pending ? '确认并开启共享' : '保存';
        return;
      }
      if (data.type !== 'connection-settings') return;
      connection = data;
      window.desktopConnection = data;
      if (state.logged) status(true, '已连接');
      $('enableShare').hidden = !data.pending || !data.online;
      $('enableShare').querySelector('span').textContent = data.network + ' · 共享暂停';
      $('connectPhone').querySelector('.pending-dot').hidden = !data.pending;
      if (!data.open && !dialog.open) return;
      $('connectionTitle').textContent = !data.online
        ? '仅本机可用'
        : data.pending
          ? '确认当前 Wi-Fi'
          : '连接手机';
      $('networkCaption').textContent = !data.online
        ? '电脑连上 Wi-Fi 后，会在这里提示你开启共享。'
        : data.pending
          ? '当前网络为「' + data.network + '」。确认前，只有本机能访问。'
          : '手机连接「' + data.network + '」，打开 App 查找这台电脑。';
      document.querySelector('.settings-card').hidden = !data.online;
      $('saveConnection').hidden = !data.online;
      $('addressRow').hidden = data.pending || !data.address;
      $('addressQR').hidden = !data.qr;
      if (data.qr) $('addressQR').src = 'data:image/svg+xml;base64,' + data.qr;
      else $('addressQR').removeAttribute('src');
      $('qrCaption').textContent = data.qr ? '相机扫码或浏览器打开' : '手机浏览器打开';
      $('requirePassword').checked = data.requirePassword;
      $('connectionPassword').value = data.password;
      $('computerAddress').textContent = data.address || '请先连接 Wi-Fi';
      $('copyAddress').disabled = !data.address;
      $('saveConnection').disabled = !data.online;
      $('saveConnection').textContent = data.pending ? '确认并开启共享' : '保存';
      updateChoice();
      error('');
      if (!dialog.open) {
        returnFocus = document.activeElement;
        dialog.showModal();
      }
      if (!data.online) $('accessHelp').hidden = true;
    });
  };
})();

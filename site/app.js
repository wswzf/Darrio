'use strict';
const screenImage = document.querySelector('#preview');
const switches = Array.from(document.querySelectorAll('[data-screen]'));
const screenNames = { home:'连接概览', nodes:'节点管理', rules:'分流规则', photo:'照片隐私' };
const statusBox = document.querySelector('#status');
let toastTimer;
function toast(text) {
  clearTimeout(toastTimer);
  statusBox.textContent = text;
  toastTimer = setTimeout(() => { statusBox.textContent = ''; }, 3200);
}
for (const button of switches) {
  button.addEventListener('click', () => {
    const key = button.dataset.screen;
    if (!Object.prototype.hasOwnProperty.call(screenNames, key)) return;
    screenImage.src = 'screens/' + key + '.png';
    screenImage.alt = 'Darrio ' + screenNames[key] + '截图';
    for (const item of switches) item.setAttribute('aria-pressed', String(item === button));
  });
}
async function copyText(value, message, button) {
  try {
    await navigator.clipboard.writeText(value);
    toast(message);
  } catch (_) {
    let field = document.querySelector('#copy-manually');
    if (!field) {
      field = document.createElement('textarea');
      field.id = 'copy-manually';
      field.readOnly = true;
      field.setAttribute('aria-label', '请选中并手动复制');
    }
    field.value = value;
    button.parentElement.insertAdjacentElement('afterend', field);
    field.focus();
    field.select();
    field.setSelectionRange(0, value.length);
    toast('请长按选中的文字，选择复制');
  }
}
document.querySelectorAll('[data-copy]').forEach(button =>
  button.addEventListener('click', () => copyText(button.dataset.copy, '已复制签名指纹', button)));
if (location.protocol === 'file:') {
  for (const item of document.querySelectorAll('a[download][data-offline]')) {
    item.addEventListener('click', event => {
      if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
      const name = item.getAttribute('href').split('/').pop();
      if (!/^[a-zA-Z0-9_.-]+$/.test(name)) return;
      const link = document.createElement('a');
      link.href = 'data:application/octet-stream;base64,' + item.dataset.offline;
      link.download = name;
      event.preventDefault();
      document.body.appendChild(link);
      link.click();
      link.remove();
    });
  }
}
if (location.protocol === 'https:' || location.protocol === 'http:') {
  const group = document.querySelector('#update-link');
  const button = document.querySelector('#copy-update');
  group.hidden = false;
  if (location.protocol === 'https:') {
    const address = new URL('files/release.json', location.href).href;
    button.addEventListener('click', () => copyText(address, '已复制更新清单地址', button));
  } else {
    button.remove();
    group.querySelector('p').textContent = '请使用 HTTPS 访问下载站，才能复制应用内更新地址。';
  }
}


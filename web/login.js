import { landscape } from './scene.js';
import { request } from './access.js';

const $ = id => document.getElementById(id);
landscape($('land'));
let register = false;
function reveal(show) {
  for (const id of ['password','confirmation']) $(id).type = show ? 'text' : 'password';
  $('reveal').textContent = show ? 'Ẩn' : 'Hiện';
  $('reveal').setAttribute('aria-pressed', String(show));
}
$('reveal').onclick = () => reveal($('password').type === 'password');
$('switch').onclick = () => {
  register = !register;
  const title = register ? 'Tạo tài khoản' : 'Đăng nhập';
  $('heading').textContent = $('enter').textContent = title;
  document.title = title + ' • Acloud';
  $('switch').textContent = register ? 'Đăng nhập' : 'Đăng ký';
  $('question').textContent = register ? 'Đã có tài khoản?' : 'Chưa có tài khoản?';
  $('rules').hidden = $('minimum').hidden = $('repeat').hidden = !register;
  $('confirmation').disabled = !register;
  $('confirmation').required = register;
  $('username').minLength = register ? 3 : 1;
  $('password').autocomplete = register ? 'new-password' : 'current-password';
  $('password').minLength = register ? 12 : 1;
  $('confirmation').value = $('password').value = '';
  $('feedback').hidden = true;
  reveal(false);
  $('username').focus();
};
$('access').onsubmit = async event => {
  event.preventDefault();
  if ($('enter').disabled) return;
  $('feedback').hidden = true;
  $('enter').disabled = $('switch').disabled = true;
  const password = $('password').value;
  try {
    if (register && password !== $('confirmation').value) throw Error('Hai mật khẩu chưa khớp. Hãy nhập lại.');
    await request(register ? 'register' : 'login', {
      user:$('username').value.trim().toLowerCase(), password, remember:$('remember').checked,
    });
    $('access').reset();
    location.replace('/');
  } catch (error) {
    $('feedback').textContent = error.message;
    $('feedback').hidden = false;
    $('enter').disabled = $('switch').disabled = false;
  }
};

export async function request(action, data) {
  const response = await fetch('/auth/' + action, {
    method:'POST', credentials:'same-origin', cache:'no-store', redirect:'error',
    headers:{ 'Content-Type':'application/json' }, body:JSON.stringify(data),
    signal:AbortSignal.timeout(20000),
  }).catch(() => { throw Error('Không kết nối được với Acloud. Hãy thử lại.'); });
  const info = await response.json().catch(() => ({}));
  if (!response.ok || !info.ok) throw Error(info.error || 'Máy chủ chưa sẵn sàng. Hãy thử lại.');
}

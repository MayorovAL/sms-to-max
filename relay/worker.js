// tg-relay: пересылка уведомлений из приложения в Telegram через Cloudflare.
//
// Зачем: api.telegram.org из России недоступен, а workers.dev - доступен.
// Телефон шлёт POST на https://<воркер>/<SECRET> с телом {"text": "..."},
// воркер добавляет токен бота и chat id (они лежат в переменных воркера)
// и отправляет в Telegram.
//
// Переменные (Settings -> Variables and Secrets, тип Secret):
//   TG_TOKEN - токен бота
//   TG_CHAT  - chat id получателя
//   SECRET   - случайная строка, она же в адресе

export default {
  async fetch(request, env) {
    const url = new URL(request.url);

    // Проверка живости: без секрета, ничего не раскрывает.
    if (request.method === 'GET') {
      return new Response('tg-relay ok', { status: 200 });
    }
    if (request.method !== 'POST') {
      return new Response('method not allowed', { status: 405 });
    }

    const path = url.pathname.replace(/^\/+|\/+$/g, '');
    if (!env.SECRET || path !== env.SECRET) {
      return new Response('forbidden', { status: 403 });
    }

    let data;
    try {
      data = await request.json();
    } catch (e) {
      return new Response('bad json', { status: 400 });
    }

    const text = data && data.text ? String(data.text).slice(0, 4000).trim() : '';
    if (!text) {
      return new Response('empty text', { status: 400 });
    }
    if (!env.TG_TOKEN || !env.TG_CHAT) {
      return new Response('worker not configured', { status: 500 });
    }

    let r;
    try {
      r = await fetch('https://api.telegram.org/bot' + env.TG_TOKEN + '/sendMessage', {
        method: 'POST',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({
          chat_id: env.TG_CHAT,
          text: text,
          disable_web_page_preview: true
        })
      });
    } catch (e) {
      return new Response('telegram unreachable: ' + (e && e.message ? e.message : 'error'), { status: 502 });
    }

    const body = await r.text();
    return new Response(body, {
      status: r.status,
      headers: { 'content-type': 'application/json; charset=utf-8' }
    });
  }
};

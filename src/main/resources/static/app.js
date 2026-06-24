let currentSessionId = null;
let currentMsgEl = null;
let messages = [];
let modelLoadTimeout;

function toggleProvider() {
    const p = document.getElementById('provider').value;
    document.getElementById('openai-key-group').style.display = p === 'openai' ? 'flex' : 'none';
    document.getElementById('ollama-url-group').style.display = p === 'ollama' ? 'flex' : 'none';
    if (p === 'ollama') loadModels();
    if (p === 'openai' && document.getElementById('openai-key').value.trim()) loadModels();
}

document.getElementById('openai-key').addEventListener('input', function () {
    clearTimeout(modelLoadTimeout);
    if (this.value.trim().length > 10)
        modelLoadTimeout = setTimeout(loadModels, 500);
});

async function loadModels() {
    const p = document.getElementById('provider').value;
    const key = document.getElementById('openai-key').value;
    const url = document.getElementById('ollama-url').value;
    const sel = document.getElementById('model-select');
    sel.innerHTML = '<option>Loading...</option>';
    const params = new URLSearchParams();
    if (key) params.set('openaiKey', key);
    if (url) params.set('ollamaUrl', url);
    try {
        const r = await fetch(`/api/models?${params}`);
        if (!r.ok) throw await r.text();
        const data = await r.json();
        sel.innerHTML = '';
        const pd = data.find(d => d.provider === p);
        const models = pd ? pd.models : [];
        if (!models.length) sel.innerHTML = '<option value="">No models found</option>';
        else models.forEach(m => { const o = document.createElement('option'); o.value = m; o.textContent = m; sel.appendChild(o); });
    } catch (e) {
        sel.innerHTML = '<option value="">Error loading models</option>';
    }
}

async function sendMessage() {
    const input = document.getElementById('user-input');
    const text = input.value.trim();
    if (!text) return;
    input.value = '';

    if (!currentSessionId) {
        document.getElementById('chat-box').innerHTML = '';
        messages = [];
    }

    const p = document.getElementById('provider').value;
    const model = document.getElementById('model-select').value;

    addMessage('user', text);
    messages.push({ role: 'user', content: text });
    document.getElementById('send-btn').disabled = true;

    startStreamingBubble();

    const body = {
        sessionId: currentSessionId,
        provider: p,
        model,
        messages: messages.slice(-20)
    };
    if (p === 'openai') body.apiKey = document.getElementById('openai-key').value;
    if (p === 'ollama') body.ollamaUrl = document.getElementById('ollama-url').value;

    try {
        const res = await fetch('/api/chat/stream', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(body)
        });

        const reader = res.body.getReader();
        const decoder = new TextDecoder();
        let buf = '';

        while (true) {
            const { done, value } = await reader.read();
            if (done) break;
            buf += decoder.decode(value, { stream: true });

            const parts = buf.split('\n\n');
            buf = parts.pop();

            for (const part of parts) {
                if (!part.trim()) continue;
                const lines = part.split('\n');
                let eventType = '';
                let data = '';
                for (const line of lines) {
                    if (line.startsWith('event:')) eventType = line.slice(6).trim();
                    else if (line.startsWith('data:')) data = line.slice(5);
                }
                handleSSEEvent(eventType, data);
            }
        }

        handleSSEEvent('done', '');
    } catch (e) {
        abortStreaming('Error: ' + e.message);
    } finally {
        document.getElementById('send-btn').disabled = false;
    }
}

function handleSSEEvent(eventType, data) {
    if (eventType === 'session') {
        const s = JSON.parse(data.trim());
        currentSessionId = s.id;
        loadSessions();
        return;
    }
    if (eventType === 'token') {
        const parsed = JSON.parse(data);
        appendToBubble(parsed.t);
        return;
    }
    if (eventType === 'done') {
        finalizeBubble();
        messages.push({ role: 'assistant', content: getBubbleContent() });
        currentMsgEl = null;
        loadSessions();
        return;
    }
    if (eventType === 'error') {
        abortStreaming(data);
        return;
    }
}

function startStreamingBubble() {
    const box = document.getElementById('chat-box');
    const div = document.createElement('div');
    div.className = 'message assistant streaming';
    div.id = 'streaming-msg';
    box.appendChild(div);
    box.scrollTop = box.scrollHeight;
    currentMsgEl = div;
}

function appendToBubble(text) {
    if (!currentMsgEl) return;
    currentMsgEl.textContent += text;
    document.getElementById('chat-box').scrollTop = document.getElementById('chat-box').scrollHeight;
}

function getBubbleContent() {
    return currentMsgEl ? currentMsgEl.textContent : '';
}

function finalizeBubble() {
    if (!currentMsgEl) return;
    const content = currentMsgEl.textContent;
    currentMsgEl.removeAttribute('id');
    currentMsgEl.classList.remove('streaming');
    currentMsgEl.innerHTML = marked.parse(content, { breaks: true });
    currentMsgEl.querySelectorAll('pre code').forEach(b => hljs.highlightElement(b));
}

function abortStreaming(msg) {
    const el = document.getElementById('streaming-msg');
    if (el) el.remove();
    currentMsgEl = null;
    if (msg) addMessage('assistant', msg);
}

function loadSessions() {
    fetch('/api/sessions').then(r => r.json()).then(sessions => {
        const list = document.getElementById('session-list');
        list.innerHTML = '';
        sessions.forEach(s => {
            const div = document.createElement('div');
            div.className = 'session-item' + (s.id === currentSessionId ? ' active' : '');
            div.innerHTML = `<span class="name">${escHtml(s.name)}</span>
                <span class="meta">${s.messageCount}</span>
                <span class="delete-btn" onclick="event.stopPropagation();deleteSession(${s.id})">×</span>`;
            div.onclick = () => selectSession(s.id);
            list.appendChild(div);
        });
    }).catch(() => {});
}

async function selectSession(id) {
    currentSessionId = id;
    document.querySelectorAll('.session-item').forEach(el => el.classList.remove('active'));
    const items = document.querySelectorAll('.session-item');
    items.forEach(el => { if (el.onclick && el.onclick.toString().includes(`selectSession(${id})`)) el.classList.add('active'); });

    const box = document.getElementById('chat-box');
    box.innerHTML = '';
    messages = [];

    try {
        const r = await fetch(`/api/sessions/${id}/messages`);
        const msgs = await r.json();
        msgs.forEach(m => {
            addMessage(m.role, m.content);
            messages.push({ role: m.role, content: m.content });
        });
    } catch (e) {}
}

async function newSession() {
    currentSessionId = null;
    document.getElementById('chat-box').innerHTML = '<div class="welcome"><p>Start typing to create a new session.</p></div>';
    messages = [];
    document.querySelectorAll('.session-item').forEach(el => el.classList.remove('active'));
}

async function deleteSession(id) {
    if (!confirm('Delete this session?')) return;
    try {
        await fetch(`/api/sessions/${id}`, { method: 'DELETE' });
        if (currentSessionId === id) {
            currentSessionId = null;
            document.getElementById('chat-box').innerHTML = '<div class="welcome"><p>Start typing to create a new session.</p></div>';
            messages = [];
        }
        loadSessions();
    } catch (e) {}
}

function addMessage(role, content, model) {
    const box = document.getElementById('chat-box');
    const div = document.createElement('div');
    div.className = 'message ' + role;
    if (role === 'user') {
        div.textContent = content;
    } else {
        div.innerHTML = marked.parse(content, { breaks: true });
        div.querySelectorAll('pre code').forEach(b => hljs.highlightElement(b));
    }
    if (model) {
        const meta = document.createElement('div');
        meta.className = 'meta';
        meta.textContent = model;
        div.appendChild(meta);
    }
    box.appendChild(div);
    box.scrollTop = box.scrollHeight;
}

function escHtml(s) { const d = document.createElement('div'); d.appendChild(document.createTextNode(s)); return d.innerHTML; }

toggleProvider();
loadModels();
loadSessions();

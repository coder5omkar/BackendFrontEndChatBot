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
        const models = pd ? pd.models.filter(m => !m.includes('embed') && !m.includes('nomic')) : [];
        if (!models.length) sel.innerHTML = '<option value="">No models found</option>';
        else {
            models.forEach(m => { const o = document.createElement('option'); o.value = m; o.textContent = m; sel.appendChild(o); });
            sel.value = models[0];
        }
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
    body.useRag = document.getElementById('rag-toggle').checked;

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
    if (eventType === 'rag') {
        const parsed = JSON.parse(data);
        showRagStatus(parsed.chunks);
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

function showRagStatus(chunks) {
    const box = document.getElementById('chat-box');
    const div = document.createElement('div');
    div.className = 'rag-status';
    div.textContent = 'RAG: ' + chunks + ' context chunk(s) retrieved';
    box.appendChild(div);
    box.scrollTop = box.scrollHeight;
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

function toggleDocSection() {
    document.querySelector('.sidebar-section-header').classList.toggle('collapsed');
    document.getElementById('doc-section').classList.toggle('collapsed');
}

function setDocStatus(msg, type) {
    let el = document.getElementById('doc-status');
    if (!el) {
        el = document.createElement('div');
        el.id = 'doc-status';
        document.getElementById('doc-section').insertBefore(el, document.getElementById('doc-list'));
    }
    el.textContent = msg;
    el.className = 'doc-status ' + (type || '');
    if (!type) { setTimeout(() => { if (el.textContent === msg) el.className = ''; }, 5000); }
}

document.getElementById('doc-file').addEventListener('change', function() {
    document.getElementById('doc-file-name').textContent = this.files[0] ? this.files[0].name : 'No file selected';
});

async function uploadDoc() {
    const input = document.getElementById('doc-file');
    const file = input.files[0];
    if (!file) return;
    const btn = document.querySelector('.doc-upload .btn-new');
    const orig = btn.textContent;
    btn.textContent = 'Processing...';
    btn.disabled = true;
    const form = new FormData();
    form.append('file', file);
    const url = document.getElementById('ollama-url').value;
    if (url) form.append('ollamaUrl', url);
    const p = document.getElementById('provider').value;
    const key = document.getElementById('openai-key').value;
    if (p === 'openai' && key) form.append('openaiKey', key);
    try {
        const r = await fetch('/api/documents/upload', { method: 'POST', body: form });
        if (!r.ok) throw new Error((await r.text()).substring(0, 200));
        input.value = '';
        document.getElementById('doc-file-name').textContent = 'No file selected';
        loadDocs();
        setDocStatus('Uploaded: ' + file.name + ' — embeddings created', 'success');
        document.getElementById('rag-toggle').checked = true;
        document.querySelector('.rag-toggle').classList.add('active');
    } catch (e) {
        setDocStatus('Failed: ' + e.message, 'error');
    } finally {
        btn.textContent = orig;
        btn.disabled = false;
    }
}

async function loadDocs() {
    try {
        const r = await fetch('/api/documents');
        const docs = await r.json();
        const list = document.getElementById('doc-list');
        list.innerHTML = '';
        docs.forEach(d => {
            const div = document.createElement('div');
            div.className = 'doc-item';
            div.innerHTML = `<span class="name">${escHtml(d.filename)}</span>
                <span class="delete-btn" onclick="event.stopPropagation();deleteDoc(${d.id})">×</span>`;
            list.appendChild(div);
        });
    } catch (e) {}
}

async function deleteDoc(id) {
    if (!confirm('Delete this document?')) return;
    try {
        await fetch(`/api/documents/${id}`, { method: 'DELETE' });
        loadDocs();
    } catch (e) {}
}

document.getElementById('rag-toggle').addEventListener('change', function() {
    document.querySelector('.rag-toggle').classList.toggle('active', this.checked);
});

toggleProvider();
loadModels();
loadSessions();
loadDocs();

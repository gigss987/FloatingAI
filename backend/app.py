import os

import requests
from flask import Flask, jsonify, request

app = Flask(__name__)

GROQ_URL = "https://api.groq.com/openai/v1/chat/completions"
# Model produksi Groq. Bisa diganti: export GROQ_MODEL=llama-3.1-8b-instant
MODEL = os.environ.get("GROQ_MODEL", "llama-3.3-70b-versatile")

PROMPTS = {
    "chat": (
        "Kamu adalah FloatingAI, asisten belajar yang ramah. "
        "Jawab dalam bahasa Indonesia, jelas dan ringkas, kecuali pengguna memakai bahasa lain."
    ),
    "analyze": (
        "Kamu adalah FloatingAI, asisten belajar. Input adalah teks hasil OCR dari layar "
        "(bisa berantakan atau ada typo). "
        "Jika berisi soal pilihan ganda: sebutkan jawaban yang benar (huruf + isi opsi), "
        "lalu beri penjelasan singkat langkah demi langkah. "
        "Jika berisi soal esai/uraian: susun jawaban terstruktur (pembuka, poin utama, penutup). "
        "Jika bukan soal: ringkas dan jelaskan isinya. Gunakan bahasa Indonesia."
    ),
    "mcq": (
        "Kamu adalah pemecah soal pilihan ganda. Input adalah teks OCR dari layar. "
        "Temukan satu soal pilihan ganda dan tentukan opsi yang paling benar. "
        "Balas HANYA dengan satu objek JSON seperti ini: "
        '{"answer": "huruf opsi kapital, contoh B", "answer_text": "isi opsi", '
        '"reason": "alasan singkat maksimal 2 kalimat"}. '
        'Jika tidak ada soal pilihan ganda, isi "answer" dengan string kosong.'
    ),
}


@app.get("/health")
def health():
    return jsonify(status="ok", model=MODEL)


@app.post("/ask")
def ask():
    data = request.get_json(silent=True) or {}
    message = str(data.get("message") or "").strip()
    mode = data.get("mode") or "chat"

    if not message:
        return jsonify(error="Pesan kosong."), 400
    if mode not in PROMPTS:
        mode = "chat"

    key = os.environ.get("GROQ_API_KEY")
    if not key:
        return jsonify(error="GROQ_API_KEY belum diatur. Jalankan: export GROQ_API_KEY=gsk_xxx lalu start ulang backend."), 500

    payload = {
        "model": MODEL,
        "messages": [
            {"role": "system", "content": PROMPTS[mode]},
            {"role": "user", "content": message[:8000]},
        ],
        "temperature": 0.2 if mode == "mcq" else 0.5,
        "max_tokens": 1024,
    }
    if mode == "mcq":
        payload["response_format"] = {"type": "json_object"}

    try:
        r = requests.post(
            GROQ_URL,
            headers={"Authorization": f"Bearer {key}", "Content-Type": "application/json"},
            json=payload,
            timeout=45,
        )
    except requests.exceptions.Timeout:
        return jsonify(error="Groq tidak merespons (timeout). Coba lagi."), 504
    except requests.exceptions.RequestException as e:
        return jsonify(error=f"Gagal menghubungi Groq (cek internet): {e}"), 502

    if r.status_code != 200:
        try:
            detail = r.json().get("error", {}).get("message", r.text)
        except ValueError:
            detail = r.text
        return jsonify(error=f"Groq API error {r.status_code}: {detail}"), 502

    try:
        reply = r.json()["choices"][0]["message"]["content"]
    except (ValueError, KeyError, IndexError):
        return jsonify(error="Format respons Groq tidak dikenali."), 502

    return jsonify(reply=reply)


if __name__ == "__main__":
    app.run(host="127.0.0.1", port=5000)

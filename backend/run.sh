#!/data/data/com.termux/files/usr/bin/bash
cd "$(dirname "$0")"
if [ -z "$GROQ_API_KEY" ]; then
  echo "GROQ_API_KEY belum diatur. Jalankan dulu:"
  echo "  export GROQ_API_KEY=gsk_isi_key_kamu"
  exit 1
fi
pip install -q -r requirements.txt
python app.py

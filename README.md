# FloatingAI

App Android (Kotlin) dengan floating window, chat AI (Groq lewat backend Flask lokal),
OCR layar (ML Kit), dan tombol "Jawab" yang mengetuk opsi pilihan ganda lewat Aksesibilitas.

## 1. Build APK (GitHub Actions)
    git init -b main
    git add .
    git commit -m "FloatingAI"
    git remote add origin https://github.com/USERNAME/FloatingAI.git
    git push -u origin main
Buka tab Actions di repo > run "Build APK" > unduh artifact "FloatingAI-debug-apk".

## 2. Backend (Termux)
    pkg install -y python
    export GROQ_API_KEY=gsk_isi_key_kamu
    bash backend/run.sh

## 3. Pasang & pakai
Buka app > langkah 1, 2, 3 berurutan. Bubble "AI" muncul; ketuk untuk buka panel,
tahan lama untuk menutup FloatingAI.

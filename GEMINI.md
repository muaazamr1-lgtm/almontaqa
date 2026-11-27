# GEMINI.md — almontaqa

## ما هذا المشروع؟

منصة عربية لمتابعة قنوات وقوائم يوتيوب بتركيز. خادم Python قياسي + SQLite + واجهة `index.html` واحدة.

## التشغيل

```bash
cd ~/projects/almontaqa
source ../scripts/env.sh
./run.sh
# http://localhost:8080
```

- البيئة الافتراضية: `.venv` (Python 3.12).
- `run.sh` يحمّل `.env` ثم يشغّل `server.py`.
- `APP_SECRET` مطلوب بطول 32+ وإلا يفشل الإقلاع.

## الفحص

```bash
.venv/bin/python -m py_compile server.py stats.py
```

## البنية

- `server.py`: خادم `ThreadingHTTPServer` + كل مسارات `/api/*` + SQLite schema. ملف ضخم؛ عدّل أقل قدر ممكن.
- `stats.py`: حساب الإحصائيات.
- `index.html`: الواجهة الكاملة (HTML/CSS/JS مضمّنة). ملف ضخم أيضًا.
- `requirements.txt`: `yt-dlp` فقط.

## البيانات

- محليًا: `data/almontaqa.sqlite3`.
- إنتاج: `/data/almontaqa.sqlite3` على volume `almontaqa_data`.
- ممنوع إضافة `data/` أو `.env` إلى Git.

## النشر

```bash
flyctl deploy --remote-only -a almontaqa
```

- قبل النشر: `~/projects/scripts/backup-fly.sh almontaqa`.
- لا تغيّر schema أو تحذف جداول في الإنتاج بدون موافقة.

## قواعد

- حافظ على العربية وRTL.
- لا تعِد كتابة `server.py` أو `index.html` بالكامل.
- اختبر أي تغيير في API محليًا قبل النشر.
- الملفات الجديدة استخدم LF، ولا تخلط CRLF مع LF داخل نفس الملف.

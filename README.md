# المُنْتَقَى (almontaqa)

منصة لمتابعة قنوات وقوائم يوتيوب بتركيز، مع تصنيفات، حد يومي للمشاهدة، إحصائيات، وحسابات أطفال مرتبطة بحساب ولي الأمر.

**الموقع:** https://almontaqa.fly.dev

## التقنية

- Python 3.12 (مكتبة `http.server` القياسية، بدون Flask/Django).
- SQLite للتخزين.
- `yt-dlp` لجلب بيانات يوتيوب.
- واجهة `index.html` واحدة (SPA) بالعربية RTL.

## التشغيل المحلي

```bash
cd ~/projects/almontaqa
python3 -m venv .venv
.venv/bin/pip install -r requirements.txt
cp .env.example .env
# ضع APP_SECRET بطول 32+ في .env
./run.sh
```

ثم افتح: http://localhost:8080

## متغيرات البيئة

| المتغير | مطلوب | الوصف |
|---|---|---|
| `APP_SECRET` | نعم | 32 حرفًا على الأقل، يُستخدم لتوقيع الجلسات |
| `ADMIN_TOKEN` | لا | توكن لوحة الإدارة |
| `DB_PATH` | لا | مسار SQLite. محليًا `./data/almontaqa.sqlite3` |
| `PORT` | لا | الافتراضي 8080 |

## البيانات

- محليًا: `data/almontaqa.sqlite3` (غير مدفوع على Git).
- على Fly: volume `almontaqa_data` مثبت على `/data`، والملف `/data/almontaqa.sqlite3`.

## النشر

```bash
source ~/projects/scripts/env.sh
cd ~/projects/almontaqa
flyctl deploy --remote-only
```

الأسرار على Fly:

```bash
flyctl secrets list -a almontaqa
```

## البنية

- `server.py` — الخادم وكل مسارات `/api/*` (ملف كبير؛ عدّل بحذر).
- `stats.py` — محرك الإحصائيات.
- `index.html` — الواجهة الكاملة.
- `requirements.txt` — `yt-dlp` فقط.

## ملاحظات

- التطبيق يرفض الإقلاع إذا كان `APP_SECRET` أقل من 32 حرفًا.
- ملفات المشروع الأصلية قد تكون CRLF؛ الملفات الجديدة يُفضّل أن تكون LF.
- المزامنة مع يوتيوب تحتاج إنترنت، وقد تكون بطيئة حسب عدد القنوات.

#!/usr/bin/env bash
# تشغيل almontaqa محليًا مع تحميل .env
set -euo pipefail
cd "$(dirname "$0")"

if [ ! -d .venv ]; then
  echo "خطأ: .venv غير موجود. شغّل: python3 -m venv .venv && .venv/bin/pip install -r requirements.txt"
  exit 1
fi

set -a
[ -f .env ] && . ./.env
set +a

exec .venv/bin/python server.py

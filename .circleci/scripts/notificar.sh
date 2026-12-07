#!/usr/bin/env bash
# Envía un correo HTML con el estado del pipeline por SMTP (Gmail).
# Uso: notificar.sh <EXITO|FALLO|APROBACION> [detalle]
# Variables (context "fcore-notificaciones"): SMTP_USER, SMTP_PASSWORD, NOTIFY_RECIPIENTS,
# opcionales SMTP_HOST y SMTP_PORT. Sin credenciales, avisa y no falla.
set -euo pipefail

ESTADO="${1:?Falta el estado}"
DETALLE="${2:-}"

if [ -z "${SMTP_USER:-}" ] || [ -z "${SMTP_PASSWORD:-}" ] || [ -z "${NOTIFY_RECIPIENTS:-}" ]; then
  echo "Sin credenciales SMTP (context fcore-notificaciones): se omite el correo."
  exit 0
fi

case "$ESTADO" in
  EXITO)      TITULO="ÉXITO";                COLOR="#2e7d32" ;;
  FALLO)      TITULO="FALLO";                COLOR="#c62828" ;;
  APROBACION) TITULO="ESPERANDO APROBACIÓN"; COLOR="#1565c0" ;;
  *)          TITULO="$ESTADO";              COLOR="#616161" ;;
esac

SHA="${CIRCLE_SHA1:0:8}"
ORIGEN="${CIRCLE_BRANCH:-desconocida}"
[ -n "${CIRCLE_PULL_REQUEST:-}" ] && ORIGEN="$ORIGEN (PR #${CIRCLE_PULL_REQUEST##*/})"
MENSAJE="$(git log -1 --pretty=%s 2>/dev/null || true)"
AUTOR="$(git log -1 --pretty=%an 2>/dev/null || true)"
URL_WORKFLOW="https://app.circleci.com/pipelines/workflows/${CIRCLE_WORKFLOW_ID:-}"
ASUNTO="[FCORE CircleCI] ${TITULO}: ${ORIGEN} (${SHA})"

CORREO="$(mktemp)"
{
  echo "From: FCORE CircleCI <${SMTP_USER}>"
  echo "To: ${NOTIFY_RECIPIENTS}"
  echo "Subject: =?UTF-8?B?$(printf '%s' "$ASUNTO" | base64 | tr -d '\n')?="
  echo "MIME-Version: 1.0"
  echo "Content-Type: text/html; charset=UTF-8"
  echo
  echo "<h2 style=\"color:${COLOR}\">FCORE CircleCI · ${TITULO}</h2>"
  echo "<table cellpadding=\"4\">"
  echo "<tr><td><b>Origen</b></td><td>${ORIGEN}</td></tr>"
  echo "<tr><td><b>Commit</b></td><td>${SHA} · ${MENSAJE}</td></tr>"
  echo "<tr><td><b>Autor</b></td><td>${AUTOR}</td></tr>"
  echo "<tr><td><b>Job</b></td><td>${CIRCLE_JOB:-}</td></tr>"
  echo "<tr><td><b>Detalle</b></td><td>${DETALLE}</td></tr>"
  echo "</table>"
  echo "<p><a href=\"${URL_WORKFLOW}\">Ver workflow</a> · <a href=\"${CIRCLE_BUILD_URL:-}\">Ver job</a></p>"
} > "$CORREO"

DESTINOS=()
IFS=',' read -ra LISTA <<< "$NOTIFY_RECIPIENTS"
for d in "${LISTA[@]}"; do
  d="$(echo "$d" | xargs)"
  [ -n "$d" ] && DESTINOS+=(--mail-rcpt "$d")
done

if curl -sS --ssl-reqd --url "smtp://${SMTP_HOST:-smtp.gmail.com}:${SMTP_PORT:-587}" \
     --user "${SMTP_USER}:${SMTP_PASSWORD}" --mail-from "${SMTP_USER}" \
     "${DESTINOS[@]}" --upload-file "$CORREO"; then
  echo "Correo ${TITULO} enviado a ${NOTIFY_RECIPIENTS}"
else
  echo "Aviso: no se pudo enviar el correo (revisa SMTP_USER / SMTP_PASSWORD)."
fi
rm -f "$CORREO"

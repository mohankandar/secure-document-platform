#!/usr/bin/env bash
set -Eeuo pipefail

ROOT="$(cd -- "$(dirname -- "$0")" && pwd -P)"
BACKEND="$ROOT/backend"
FRONTEND="$ROOT/frontend/securedoc-ui"
STATE_ROOT="${LEXAVAULT_LOCAL_STATE_DIR:-$ROOT/../runtime}"
RUN="$STATE_ROOT/run"
LOG_ROOT="${LEXAVAULT_LOCAL_LOG_DIR:-$ROOT/../logs}"
BACKEND_LOG_DIR="$LOG_ROOT/backend"
FRONTEND_LOG_DIR="$LOG_ROOT/frontend"
# Task 0139: the product names no model. Local development names it in lexavault-ai.properties (not committed; see
# README.md, "AI settings"), SECUREDOC_AI_MODEL or --model.
AI_SETTINGS="$ROOT/lexavault-ai.properties"
setting() { [[ -f "$AI_SETTINGS" ]] && sed -n "s/^[[:space:]]*$1[[:space:]]*[=:][[:space:]]*//p" "$AI_SETTINGS" | tail -n 1 | tr -d '\r' || true; }
MODEL="${SECUREDOC_AI_MODEL:-$(setting 'securedoc\.ai\.model')}"
VISION_MODEL="${SECUREDOC_AI_VISION_MODEL:-$(setting 'securedoc\.ai\.vision\.model')}"
AI_LINK="${SECUREDOC_AI_BASE_URL:-$(setting 'securedoc\.ai\.base-url')}"
AI_LINK="${AI_LINK:-http://localhost:11434}"
# Task 0149: local runs turn a thinking model's thinking off (the standard reasoning_effort "none"), as before 0139.
REASONING_EFFORT="${SECUREDOC_AI_REASONING_EFFORT:-$(setting 'securedoc\.ai\.reasoning-effort')}"
REASONING_EFFORT="${REASONING_EFFORT:-none}"
BACK=true
FRONT=true
WATCH=false

usage() {
  echo "Usage: bash Start-LexaVault-Local.sh [--backend-only|--frontend-only] [--model NAME] [--enable-watched-folder]"
  echo "PostgreSQL and the AI server must be started manually. Windows WIA scanner bridge is not started."
}
while (($#)); do
  case "$1" in
    --backend-only) FRONT=false ;;
    --frontend-only) BACK=false ;;
    --model) [[ $# -ge 2 && -n "$2" ]] || { echo "Missing model" >&2; exit 2; }; MODEL="$2"; shift ;;
    --enable-watched-folder) WATCH=true ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $1" >&2; usage >&2; exit 2 ;;
  esac
  shift
done

require() { command -v "$1" >/dev/null || { echo "Missing required command: $1" >&2; exit 1; }; }
port_ready() { (echo >"/dev/tcp/127.0.0.1/$1") >/dev/null 2>&1; }
start_tick() { awk '{print $22}' "/proc/$1/stat"; }
owned() {
  local name="$1" file="$RUN/$1.pid" pid tick
  [[ -f "$file" ]] || return 1
  read -r pid tick <"$file" || return 1
  [[ "$pid" =~ ^[0-9]+$ && "$tick" =~ ^[0-9]+$ && -r "/proc/$pid/stat" ]] || return 1
  [[ "$(start_tick "$pid")" == "$tick" ]]
}
launch() {
  local name="$1" port="$2" workdir="$3"
  shift 3
  if owned "$name"; then
    echo "$name already launched by Ubuntu script."
    return
  fi
  if port_ready "$port"; then
    echo "Port $port is already occupied; refusing to replace existing $name process." >&2
    return 1
  fi
  (
    cd -- "$workdir"
    exec setsid "$@"
  ) >/dev/null 2>&1 </dev/null &
  local pid=$!
  sleep 0.2
  if [[ ! -r "/proc/$pid/stat" ]]; then
    echo "$name exited immediately. Check $BACKEND_LOG_DIR/securedoc-platform.json or $FRONTEND_LOG_DIR/frontend.log" >&2
    return 1
  fi
  printf '%s %s\n' "$pid" "$(start_tick "$pid")" >"$RUN/$name.pid"
  local deadline=$((SECONDS + 120))
  while ((SECONDS < deadline)); do
    if ! kill -0 "$pid" 2>/dev/null; then
      echo "$name exited. Check $BACKEND_LOG_DIR/securedoc-platform.json or $FRONTEND_LOG_DIR/frontend.log" >&2
      return 1
    fi
    if port_ready "$port"; then
      echo "$name listening on localhost:$port"
      return
    fi
    sleep 1
  done
  echo "$name did not become available. Check $BACKEND_LOG_DIR/securedoc-platform.json or $FRONTEND_LOG_DIR/frontend.log" >&2
  return 1
}

mkdir -p -- "$RUN" "$BACKEND_LOG_DIR" "$FRONTEND_LOG_DIR" "$STATE_ROOT/storage"
echo "=== LexaVault Ubuntu LOCAL startup ==="
echo "Only LexaVault processes are launched. PostgreSQL, Ollama, Docker and Keycloak are managed manually."
if "$BACK"; then
  for tool in java tesseract curl setsid; do require "$tool"; done
  JAR="$BACKEND/securedoc-api/target/securedoc-api-0.1.0-SNAPSHOT.jar"
  [[ -f "$JAR" ]] || { echo "Backend JAR missing; run bash Build-LexaVault-All.sh first." >&2; exit 1; }
  port_ready 5432 || { echo "PostgreSQL not available on localhost:5432." >&2; exit 1; }
  [[ -n "$MODEL" ]] || { echo "No text model is named: set securedoc.ai.model in $AI_SETTINGS (see README.md, 'AI settings') or pass --model." >&2; exit 1; }
  # Task 0139: the AI server is asked in the connector's own format (GET /v1/models).
  curl -fsS --max-time 5 "${AI_LINK%/}/v1/models" >"$RUN/ai-models.json" || {
    echo "The AI server at $AI_LINK is not running. Start it manually (for a local server: sudo systemctl start ollama)." >&2
    exit 1
  }
  if ! grep -Fq "\"$MODEL\"" "$RUN/ai-models.json"; then
    echo "The AI server does not offer the model $MODEL; install it there first." >&2
    exit 1
  fi
  export SECUREDOC_AI_SETTINGS="$AI_SETTINGS"
  export SECUREDOC_AI_MODEL="$MODEL"
  export SECUREDOC_AI_REASONING_EFFORT="$REASONING_EFFORT"
  export SECUREDOC_AI_VISION_MODEL="$VISION_MODEL"
  # Task 0049: AI requests at once per AI server. This script never starts Ollama; it says so if its setting differs.
  export SECUREDOC_AI_REQUESTS_AT_ONCE="${SECUREDOC_AI_REQUESTS_AT_ONCE:-2}"
  [[ "$SECUREDOC_AI_REQUESTS_AT_ONCE" =~ ^[0-9]+$ ]] && (( 10#$SECUREDOC_AI_REQUESTS_AT_ONCE >= 1 && 10#$SECUREDOC_AI_REQUESTS_AT_ONCE <= 64 )) || {
    echo "SECUREDOC_AI_REQUESTS_AT_ONCE must be an integer between 1 and 64." >&2
    exit 1
  }
  OLLAMA_PARALLEL="$(systemctl show ollama -p Environment 2>/dev/null | grep -o 'OLLAMA_NUM_PARALLEL=[0-9]*' | cut -d= -f2 || true)"
  if [[ "$OLLAMA_PARALLEL" != "$SECUREDOC_AI_REQUESTS_AT_ONCE" ]]; then
    echo "LexaVault sends $SECUREDOC_AI_REQUESTS_AT_ONCE AI requests at once; the Ollama service has OLLAMA_NUM_PARALLEL ${OLLAMA_PARALLEL:-not set}. It was not restarted."
  fi
  export SECUREDOC_AI_PROVIDER=openai-compatible
  export SECUREDOC_AI_BASE_URL="$AI_LINK"
  export SECUREDOC_LOGGING_CONFIG="classpath:logback-json-rolling.xml"
  export SECUREDOC_LOG_DIR="$BACKEND_LOG_DIR"
  export SECUREDOC_LOG_MAX_FILE_SIZE="${SECUREDOC_LOG_MAX_FILE_SIZE:-25MB}"
  export SECUREDOC_LOG_MAX_HISTORY="${SECUREDOC_LOG_MAX_HISTORY:-14}"
  export SECUREDOC_LOG_TOTAL_SIZE_CAP="${SECUREDOC_LOG_TOTAL_SIZE_CAP:-1GB}"
  export SECUREDOC_STORAGE_LOCAL_ROOT_PATH="$STATE_ROOT/storage"
  if "$WATCH"; then
    WATCH_ROOT="${SECUREDOC_WATCHED_FOLDER_ROOT_PATH:-$STATE_ROOT/watched-intake}"
    [[ -d "$WATCH_ROOT" && -r "$WATCH_ROOT" ]] || { echo "Watched folder missing/unreadable: $WATCH_ROOT" >&2; exit 1; }
    export SECUREDOC_WATCHED_FOLDER_ROOT_PATH="$WATCH_ROOT"
    export SECUREDOC_WATCHED_FOLDER_ENABLED=true
    export SECUREDOC_WATCHED_FOLDER_SCHEDULING_ENABLED=true
  else
    export SECUREDOC_WATCHED_FOLDER_ENABLED=false
    export SECUREDOC_WATCHED_FOLDER_SCHEDULING_ENABLED=false
  fi
  # Task 0037: the schema step (and on a fresh database setup and the demo step) before the backend starts.
  LEXAVAULT_JAR="$JAR" bash "$ROOT/scripts/Initialize-LexaVault-LocalDatabase.sh"
  launch backend 8080 "$BACKEND" java -jar "$JAR" --spring.profiles.active=local --spring.main.banner-mode=off
fi
if "$FRONT"; then
  for tool in node npm python3 setsid; do require "$tool"; done
  [[ -d "$FRONTEND/node_modules" ]] || { echo "Frontend dependencies missing. Run npm ci in frontend/securedoc-ui." >&2; exit 1; }
  export VITE_SECURITY_MODE=LOCAL
  launch frontend 5173 "$FRONTEND" python3 "$ROOT/scripts/lexavault-rolling-runner.py" "$FRONTEND_LOG_DIR/frontend.log" npm run dev -- --host "${LEXAVAULT_UI_ADDRESS:-127.0.0.1}" --port 5173 --strictPort
fi
echo "Startup checks complete. Logs: $LOG_ROOT; process records: $RUN"
echo "UI: http://localhost:5173  API: http://localhost:8080"
echo "Stop: bash Stop-LexaVault-Local.sh"

#!/usr/bin/env bash
# Task 0306: makes a fresh Lambda Ubuntu GPU instance (Lambda Stack image) a LexaVault proof machine.
# Runs ON THE INSTANCE, as ubuntu, after push.sh has copied ~/lv-in. Safe to run again (each step checks first).
#
#   ssh -i ~/.ssh/lexavault-lambda ubuntu@<ip> 'bash ~/lv-in/setup.sh'
#
# What it sets up, all on this machine only:
#   - Docker (for the throwaway PostgreSQL container owner-run makes), Java 21 JDK (the app; javac for the scorer),
#     Node 22 (owner-run), PowerShell 7 (owner-run's install steps), Tesseract and poppler, Python venv for docTR on CUDA;
#   - the AI server (Ollama) bound to 127.0.0.1 only, with the two models named in lexavault-ai.properties;
#   - the repository from the git bundle, the built jars, the made-up test sets and their answer keys, docTR's models;
#   - the docTR reading service on 127.0.0.1:8765.
# Nothing listens on the public address but SSH. No password, key or token is copied here (push.sh sends none).
set -euo pipefail
IN=~/lv-in
LV=~/lexavault
log() { printf '%s %s\n' "$(date '+%H:%M:%S')" "$*"; }
need() { command -v "$1" >/dev/null 2>&1; }

log 'packages'
sudo apt-get update -qq
sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq --no-install-recommends \
  openjdk-21-jdk-headless tesseract-ocr poppler-utils python3-venv python3-pip curl ca-certificates gnupg unzip >/dev/null
if ! need docker; then sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq docker.io >/dev/null; fi
sudo usermod -aG docker ubuntu || true
if ! need node || ! node --version | grep -q '^v22'; then
  curl -fsSL https://deb.nodesource.com/setup_22.x | sudo -E bash - >/dev/null
  sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq nodejs >/dev/null
fi
if ! need pwsh; then
  . /etc/os-release
  curl -fsSL "https://packages.microsoft.com/config/ubuntu/${VERSION_ID}/packages-microsoft-prod.deb" -o /tmp/ms.deb
  sudo dpkg -i /tmp/ms.deb >/dev/null && sudo apt-get update -qq && sudo apt-get install -y -qq powershell >/dev/null
fi

# Tesseract 5, as on the owner's machine (Ubuntu 22.04 has 4.1): the tesseract-ocr5 PPA, its key fetched by its
# Launchpad fingerprint (add-apt-repository hung on Launchpad's API on 9 Dec).
if ! tesseract --version 2>&1 | head -1 | grep -q ' v\?5\.'; then
  fp=03645B99FA4163FE8C2508BC3A788ED11EFFCAF9
  curl -fsSL "https://keyserver.ubuntu.com/pks/lookup?op=get&search=0x$fp" | sudo gpg --dearmor --yes -o /usr/share/keyrings/tesseract-ocr5.gpg
  echo "deb [signed-by=/usr/share/keyrings/tesseract-ocr5.gpg] https://ppa.launchpadcontent.net/alex-p/tesseract-ocr5/ubuntu $(. /etc/os-release; echo $VERSION_CODENAME) main" \
    | sudo tee /etc/apt/sources.list.d/tesseract-ocr5.list >/dev/null
  sudo apt-get update -qq -o Dir::Etc::sourcelist=sources.list.d/tesseract-ocr5.list -o Dir::Etc::sourceparts=- -o APT::Get::List-Cleanup=0
fi
# The language data comes in its own packages: Tesseract 5 reads only its own folder, so the 4.x English data left by
# Ubuntu is not seen (9 Dec: 0 languages, every OCR call failed, every case stopped LV-PRC-005).
sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq tesseract-ocr tesseract-ocr-eng tesseract-ocr-osd >/dev/null
tesseract --list-langs 2>/dev/null | grep -qx eng || { echo "Tesseract has no English language data; stopping" >&2; exit 1; }
log "$(tesseract --version 2>&1 | head -1), English data present"

log 'AI server (127.0.0.1 only)'
if ! need ollama; then curl -fsSL https://ollama.com/install.sh | sh >/dev/null; fi
sudo mkdir -p /etc/systemd/system/ollama.service.d
printf '[Service]\nEnvironment=OLLAMA_HOST=127.0.0.1:11434\nEnvironment=OLLAMA_KEEP_ALIVE=60m\n' \
  | sudo tee /etc/systemd/system/ollama.service.d/local.conf >/dev/null
sudo systemctl daemon-reload && sudo systemctl restart ollama
for i in $(seq 1 30); do curl -sf 127.0.0.1:11434/api/tags >/dev/null && break; sleep 1; done
# The model names are read from the settings file and never printed.
for key in securedoc.ai.model securedoc.ai.vision.model; do
  m=$(grep "^${key}=" "$IN/lexavault-ai.properties" | cut -d= -f2-)
  [ -n "$m" ] || { echo "STOPPED: $key missing in lexavault-ai.properties"; exit 1; }
  ollama list | awk '{print $1}' | grep -qx "$m" || ollama pull "$m" >/dev/null
done
log "AI models ready ($(ollama list | tail -n +2 | wc -l) on the server)"

log 'repository, jars, sets'
mkdir -p "$LV"
if [ ! -d "$LV/repo/.git" ]; then git clone -q "$IN/repo.bundle" "$LV/repo"; else git -C "$LV/repo" fetch -q "$IN/repo.bundle" HEAD; fi
git -C "$LV/repo" checkout -q -f --detach "$(cat "$IN/commit")"   # -f: drops the last run's Linux patch
if ! grep -q 'Task 0306' "$LV/repo/test-tools/owner-run/owner-run.mjs"; then git -C "$LV/repo" apply "$IN/linux.patch"; fi
mkdir -p "$LV/repo/backend/securedoc-api/target" "$LV/repo/backend/securedoc-setup/target"
cp "$IN"/jars/securedoc-api-*.jar "$LV/repo/backend/securedoc-api/target/"
cp "$IN"/jars/securedoc-setup-*.jar "$LV/repo/backend/securedoc-setup/target/"
touch "$LV"/repo/backend/securedoc-*/target/*.jar   # newer than the commit, so owner-run's jar check passes
cp "$IN/lexavault-ai.properties" "$LV/repo/"
mkdir -p "$LV/test-pdfs" "$LV/queue/test-sets"
tar -xzf "$IN/sets.tgz" -C "$LV/test-pdfs"
tar -xzf "$IN/expected.tgz" -C "$LV/queue/test-sets"
mkdir -p ~/.m2/repository && tar -xzf "$IN/m2-scorer.tgz" -C ~/.m2/repository

log 'docTR reading service (CUDA)'
# Python 3.12, as on the owner's machine: the pinned torch has no build for Ubuntu 22.04's own Python 3.10.
if ! need python3.12; then
  sudo add-apt-repository -y ppa:deadsnakes/ppa >/dev/null
  sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq python3.12 python3.12-venv >/dev/null
fi
if [ -x "$LV/reading-venv/bin/python" ] && ! "$LV/reading-venv/bin/python" -c 'import torch' 2>/dev/null; then
  rm -rf "$LV/reading-venv"   # a venv an earlier try left half made
fi
if [ ! -x "$LV/reading-venv/bin/python" ]; then
  python3.12 -m venv "$LV/reading-venv"
  "$LV/reading-venv/bin/pip" install -q --upgrade pip
  # The GPU build the reading service's requirements name (README there); the rest pinned by requirements-doctr.txt.
  # CUDA 13 wheels run on a 580+ driver (CUDA minor-version compatibility); cu130 if the cu132 build sees no GPU.
  "$LV/reading-venv/bin/pip" install -q --index-url https://download.pytorch.org/whl/cu132 torch==2.15.0+cu132 torchvision==0.29.2+cu132
  if ! "$LV/reading-venv/bin/python" -c 'import torch,sys; sys.exit(0 if torch.cuda.is_available() else 1)'; then
    "$LV/reading-venv/bin/pip" install -q --force-reinstall --index-url https://download.pytorch.org/whl/cu130 torch==2.15.0+cu130 torchvision==0.29.2+cu130
  fi
  grep -vE '^(torch|torchvision)==' "$LV/repo/reading-service/requirements-doctr.txt" > /tmp/req-doctr.txt
  "$LV/reading-venv/bin/pip" install -q -r /tmp/req-doctr.txt
fi
"$LV/reading-venv/bin/python" -c 'import torch,sys; sys.exit(0 if torch.cuda.is_available() else 1)' \
  || { echo 'STOPPED: torch sees no GPU (driver older than CUDA 13.2?)'; nvidia-smi | head -4; exit 1; }
mkdir -p "$LV/reading-models" && tar -xzf "$IN/reading-models.tgz" -C "$LV/reading-models"
if ! curl -sf 127.0.0.1:8765/v1/health >/dev/null; then
  # setsid and no inherited input: the service outlives this SSH session and does not hold it open.
  (cd "$LV/repo/reading-service" && setsid nohup "$LV/reading-venv/bin/python" reading_service.py --engine doctr \
     --models "$LV/reading-models" --device cuda > "$LV/reading-service.log" 2>&1 < /dev/null &)
  for i in $(seq 1 60); do curl -sf 127.0.0.1:8765/v1/health >/dev/null && break; sleep 2; done
fi
curl -sf 127.0.0.1:8765/v1/health | grep -q '"status": "ok"' || { echo 'STOPPED: the reading service did not start'; tail -5 "$LV/reading-service.log"; exit 1; }

log 'checks'
nvidia-smi --query-gpu=name,memory.total --format=csv,noheader
# Ours (AI server, reading service) must listen on 127.0.0.1 only. Lambda's own services (its browser terminal and
# notebook, which the owner uses) are left as they are and only listed.
ours=$(ss -ltnH | awk '{print $4}' | grep -E ':(11434|8765)$' | grep -vE '^(127\.0\.0\.1|\[::1\]):' || true)
if [ -n "$ours" ]; then echo "STOPPED: the AI server or the reading service listens on a public address: $ours"; exit 1; fi
echo "other listening ports (Lambda's own, not ours): $(ss -ltnH | awk '{print $4}' | grep -vE '^(127\.0\.0\.1|\[::1\]):' | tr '\n' ' ')"
log "READY: commit $(git -C "$LV/repo" log -1 --format=%h), sets: $(ls "$LV/test-pdfs" | tr '\n' ' ')"

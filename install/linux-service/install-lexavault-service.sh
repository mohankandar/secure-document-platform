#!/usr/bin/env bash
# Installs LexaVault as a Linux service (systemd). Read docs/install/INSTALL.md, "Run LexaVault as a Linux service", first.
#
#   install-lexavault-service.sh --what-if | --apply [--package <folder>] [--java <path>] [--start]
#
# --what-if checks everything and prints every step without changing anything. --apply does them (as root).
# Every check runs before the first change; a refusal (SERVICE_INSTALL_REFUSED) changes nothing.
# The script never prints a setting's value.
#
# It makes the account lexavault (no login, no home), puts the package read-only under /opt/lexavault/<version> with
# /opt/lexavault/current pointing to it, gives the settings in /etc/lexavault to root:lexavault, makes the service's
# folders, and installs and enables lexavault.service. The settings files are yours to write first:
# /etc/lexavault/lexavault.env (lexavault.env.example) and /etc/lexavault/application.properties.
set -uo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
mode=""; package="$(cd "$here/../.." && pwd)"; java=""; start=no
while [ $# -gt 0 ]; do
  case "$1" in
    --what-if) mode=what-if ;;
    --apply) mode=apply ;;
    --package) package="${2:-}"; shift ;;
    --java) java="${2:-}"; shift ;;
    --start) start=yes ;;
    *) echo "SERVICE_INSTALL_REFUSED unknown option $1 nothing was changed"; exit 2 ;;
  esac
  shift
done
[ -n "$mode" ] || { echo "SERVICE_INSTALL_REFUSED give --what-if or --apply nothing was changed"; exit 2; }

# The installation's fixed places (the unit names them too).
ETC=/etc/lexavault; ENV_FILE=$ETC/lexavault.env; PROPS=$ETC/application.properties
OPT=/opt/lexavault; LIB=/var/lib/lexavault; STORAGE=$LIB/storage; ERASE_LOG=/var/lib/lexavault-erase-log; LOGS=/var/log/lexavault
UNIT=/etc/systemd/system/lexavault.service; ACCOUNT=lexavault
REPLAY_UNIT=/etc/systemd/system/lexavault-erase-replay.service

refusals=()
refuse() { refusals+=("$1"); }
check() { echo "SERVICE_CHECK $1"; }

# The nearest folder that exists, for a path that may not exist yet.
existing() { local p="$1"; while [ ! -e "$p" ] && [ "$p" != / ]; do p="$(dirname "$p")"; done; echo "$p"; }
# Rights of a file as octal, and its owner: "<mode> <owner>".
rights() { stat -c '%a %U' "$1" 2>/dev/null; }
# Readable by anyone but its owner and group (the last digit is not 0)?
others_read() { local m; m="$(stat -c '%a' "$1")"; [ "${m: -1}" != 0 ]; }

# 1. Where and as whom.
[ "$mode" = what-if ] || [ "$(id -u)" = 0 ] || refuse "run --apply as root"
command -v systemctl >/dev/null 2>&1 || refuse "systemd's systemctl was not found: this install needs systemd"
command -v curl >/dev/null 2>&1 || refuse "curl was not found (the service's ready check uses it)"
if command -v systemctl >/dev/null 2>&1; then check "systemd=$(systemctl --version | head -1 | awk '{print $2}')"; fi

# 2. The package.
if [ ! -f "$package/lexavault.jar" ] || [ ! -f "$package/VERSION" ]; then
  refuse "the package folder has no lexavault.jar and VERSION"
  version=""
else
  version="$(head -1 "$package/VERSION" | awk '{print $2}')"
  if ! [[ "$version" =~ ^[A-Za-z0-9._-]{1,64}$ ]]; then refuse "the package's VERSION has no usable version"; version=""; fi
fi
[ -f "$here/lexavault.service" ] && [ -f "$here/wait-until-ready.sh" ] || refuse "the package's install/linux-service folder is incomplete"
check "package=${version:-unknown}"

# 3. Java 21, read from its own release file (nothing is printed from it).
if [ -z "$java" ]; then java="$(command -v java 2>/dev/null || true)"; fi
if [ -n "$java" ]; then java="$(readlink -f "$java")"; fi
if [ -z "$java" ] || [ ! -x "$java" ]; then
  refuse "no Java found (give --java <path to bin/java>)"
else
  release="$(dirname "$(dirname "$java")")/release"
  jv="$(sed -n 's/^JAVA_VERSION="\{0,1\}\(1\.\)\{0,1\}\([0-9]*\).*/\2/p' "$release" 2>/dev/null | head -1)"
  check "java=JAVA_${jv:-UNREADABLE}"
  [ "$jv" = 21 ] || refuse "LexaVault runs on Java 21 only (INSTALL.md); this Java is ${jv:-not readable}"
  [[ "$java" =~ ^/[A-Za-z0-9._/+-]+$ ]] || refuse "the Java path holds characters the unit can't take"
fi

# 4. The settings: KEY=VALUE, no secret, the folders the service may write to.
declare -A setting=()
if [ ! -f "$ENV_FILE" ]; then
  refuse "$ENV_FILE is missing (copy lexavault.env.example and fill it in)"
else
  [ "$(stat -c '%U' "$ENV_FILE")" = root ] || refuse "$ENV_FILE must belong to root"
  others_read "$ENV_FILE" && refuse "$ENV_FILE can be read by anyone (it must be 0640 or tighter)"
  n=0
  while IFS= read -r line || [ -n "$line" ]; do
    n=$((n + 1))
    text="$(echo "$line" | sed 's/^[[:space:]]*//;s/[[:space:]]*$//')"
    [ -z "$text" ] && continue
    [ "${text:0:1}" = '#' ] && continue
    key="${text%%=*}"
    if [ "$key" = "$text" ] || ! [[ "$key" =~ ^[A-Z][A-Z0-9_]*$ ]]; then refuse "settings line $n: not KEY=VALUE"; continue; fi
    value="${text#*=}"
    if [[ "$key" =~ PASSWORD|PASSWD|TOKEN|SECRET|PRIVATE|CREDENTIAL|API_?KEY ]] && ! [[ "$key" =~ FILE$ ]]; then
      refuse "settings line $n: $key is a secret; it never goes in $ENV_FILE (application.properties)"; continue
    fi
    if echo "$value" | grep -qiE 'password=|secret=|token='; then refuse "settings line $n: ${key}'s value holds a secret"; continue; fi
    if [ -n "${setting[$key]+set}" ]; then refuse "settings line $n: $key given twice"; continue; fi
    setting[$key]="$value"
  done < "$ENV_FILE"
  [[ "${setting[LEXAVAULT_MAX_HEAP]:-}" =~ ^[0-9]+[mMgG]$ ]] || refuse "LEXAVAULT_MAX_HEAP must be set to a number and m or g (the largest Java heap)"
  under() { case "$1" in "$2"|"$2"/*) return 0 ;; *) return 1 ;; esac; }
  [ -n "${setting[SECUREDOC_STORAGE_LOCAL_ROOT_PATH]:-}" ] && under "${setting[SECUREDOC_STORAGE_LOCAL_ROOT_PATH]}" "$STORAGE" \
    || refuse "SECUREDOC_STORAGE_LOCAL_ROOT_PATH must be $STORAGE or under it (the only storage the service may write to)"
  [ -n "${setting[PLATFORM_ERASELOG_LOCATION]:-}" ] && under "${setting[PLATFORM_ERASELOG_LOCATION]}" "$ERASE_LOG" \
    || refuse "PLATFORM_ERASELOG_LOCATION must be $ERASE_LOG or under it"
  for k in SECUREDOC_LOG_DIR PLATFORM_TENANT_CONFIG SECUREDOC_PRODUCT_TELEMETRY_OUTPUT_PATH; do
    [ -z "${setting[$k]+set}" ] || refuse "$k is set by the service itself; leave it out of $ENV_FILE"
  done
  if [ -n "${setting[PLATFORM_CRYPTO_VAULT_SECRETIDFILE]:-}" ]; then
    f="${setting[PLATFORM_CRYPTO_VAULT_SECRETIDFILE]}"
    # The install gives this file to the service's account: only a file of its own under /etc/lexavault, never another one.
    if ! [[ "$f" =~ ^/etc/lexavault/[A-Za-z0-9._/-]+$ ]] || [[ "$f" == *..* ]]; then
      refuse "the key service's secret-id file (PLATFORM_CRYPTO_VAULT_SECRETIDFILE) must be a plain path under /etc/lexavault/"
    elif [ -L "$f" ]; then refuse "the key service's secret-id file (PLATFORM_CRYPTO_VAULT_SECRETIDFILE) must not be a link"
    elif [ ! -f "$f" ]; then refuse "the key service's secret-id file (PLATFORM_CRYPTO_VAULT_SECRETIDFILE) is missing"
    else m="$(stat -c '%a' "$f")"; [ "${m:1}" = 00 ] || refuse "the key service's secret-id file must be readable by its owner only (0400)"; fi
  fi
  check "settings=$((${#setting[@]})) keys read"
fi
if [ ! -f "$PROPS" ]; then
  refuse "$PROPS is missing (copy application.properties.example and fill it in)"
else
  [ "$(stat -c '%U' "$PROPS")" = root ] || refuse "$PROPS must belong to root"
  others_read "$PROPS" && refuse "$PROPS can be read by anyone (it must be 0640 or tighter)"
fi

# 5. The erase log on another file system than the storage (ERASE_LOG.md). The database's disk can't be checked here.
storage_fs="$(findmnt -n -o TARGET -T "$(existing "$STORAGE")" 2>/dev/null)"
erase_fs="$(findmnt -n -o TARGET -T "$(existing "$ERASE_LOG")" 2>/dev/null)"
check "storage-mount=$storage_fs erase-log-mount=$erase_fs"
if [ -z "$storage_fs" ] || [ -z "$erase_fs" ]; then refuse "the file systems of $STORAGE and $ERASE_LOG could not be read"
elif [ "$storage_fs" = "$erase_fs" ]; then refuse "the erase log ($ERASE_LOG) is on the same file system as the storage: mount its own file system there first"
fi

# 6. The account, if it exists already, has no login.
if id "$ACCOUNT" >/dev/null 2>&1; then
  shell="$(getent passwd "$ACCOUNT" | cut -d: -f7)"
  case "$shell" in */nologin|*/false) check "account=$ACCOUNT exists, no login" ;; *) refuse "the account $ACCOUNT exists with a login shell" ;; esac
  account_exists=yes
else
  check "account=$ACCOUNT (to be made)"; account_exists=no
fi
[ -e "$UNIT" ] && check "unit=$UNIT exists (replaced)"

if [ "${#refusals[@]}" -gt 0 ]; then
  for why in "${refusals[@]}"; do echo "SERVICE_INSTALL_REFUSED $why"; done
  echo "SERVICE_INSTALL_REFUSED count=${#refusals[@]} nothing was changed"
  exit 2
fi

# The steps, printed first; done one by one with --apply, stopping at the first that fails.
steps=()
step() { steps+=("$1"$'\t'"$2"); }
if [ "$account_exists" = no ]; then
  getent group "$ACCOUNT" >/dev/null 2>&1 || step "the group $ACCOUNT" "groupadd --system $ACCOUNT"
  step "the account $ACCOUNT (no login, no home)" "useradd --system --gid $ACCOUNT --no-create-home --home-dir /nonexistent --shell /usr/sbin/nologin $ACCOUNT"
fi
step "the package, read-only, at $OPT/$version" "install -d -o root -g root -m 0755 $OPT/$version && cp -R '$package/.' $OPT/$version/ && chown -R root:root $OPT/$version && chmod -R go-w,a+rX $OPT/$version"
step "$OPT/current points to $version" "ln -sfn $OPT/$version $OPT/current"
step "the settings, readable by $ACCOUNT only" "chown root:$ACCOUNT $ETC && chmod 0750 $ETC && chown root:$ACCOUNT $ENV_FILE $PROPS && chmod 0640 $ENV_FILE $PROPS"
for f in "$ETC/platform-tenant.properties" "$ETC/lexavault-ai.properties"; do
  [ -f "$f" ] && step "$(basename "$f"), readable by $ACCOUNT only" "chown root:$ACCOUNT $f && chmod 0640 $f"
done
if [ -n "${setting[PLATFORM_CRYPTO_VAULT_SECRETIDFILE]:-}" ]; then
  step "the key service's secret-id file, for $ACCOUNT only" "chown $ACCOUNT:$ACCOUNT '${setting[PLATFORM_CRYPTO_VAULT_SECRETIDFILE]}' && chmod 0400 '${setting[PLATFORM_CRYPTO_VAULT_SECRETIDFILE]}'"
fi
step "LexaVault's folders" "install -d -o $ACCOUNT -g $ACCOUNT -m 0700 $LIB $STORAGE $ERASE_LOG && install -d -o $ACCOUNT -g $ACCOUNT -m 0750 $LOGS"
step "the unit $UNIT (Java: the one checked above)" "sed 's#^ExecStart=/usr/bin/java #ExecStart=$java #' '$here/lexavault.service' > $UNIT && chmod 0644 $UNIT"
step "the unit $REPLAY_UNIT, for a restore (never started with the machine)" "sed 's#^ExecStart=/usr/bin/java #ExecStart=$java #' '$here/lexavault-erase-replay.service' > $REPLAY_UNIT && chmod 0644 $REPLAY_UNIT"
step "systemd reads it, and starts LexaVault with the machine" "systemctl daemon-reload && systemctl enable lexavault.service"
[ "$start" = yes ] && step "start LexaVault (returns once it takes requests)" "systemctl start lexavault.service"

count="${#steps[@]}"; i=0
for s in "${steps[@]}"; do i=$((i + 1)); echo "SERVICE_PLAN $i/$count ${s%%$'\t'*}: ${s#*$'\t'}"; done
if [ "$mode" = what-if ]; then echo "SERVICE_INSTALL_DRY_RUN steps=$count nothing was changed"; exit 0; fi
i=0
for s in "${steps[@]}"; do
  i=$((i + 1))
  if ! bash -c "${s#*$'\t'}"; then echo "SERVICE_INSTALL_FAILED step $i/$count ${s%%$'\t'*}"; exit 1; fi
done
echo "SERVICE_INSTALL_DONE steps=$count version=$version"

#!/usr/bin/env bash
# Stops and removes the LexaVault Linux service that install-lexavault-service.sh made.
#
#   remove-lexavault-service.sh --what-if | --apply
#
# LexaVault stops gracefully first (work in hand finishes). Only the units go (LexaVault's and its erase replay's): the package under /opt/lexavault, the
# settings in /etc/lexavault, the storage, the erase log, the logs and the account stay.
set -uo pipefail
mode=""
for a in "$@"; do
  case "$a" in
    --what-if) mode=what-if ;;
    --apply) mode=apply ;;
    *) echo "SERVICE_REMOVE_REFUSED unknown option $a nothing was changed"; exit 2 ;;
  esac
done
[ -n "$mode" ] || { echo "SERVICE_REMOVE_REFUSED give --what-if or --apply nothing was changed"; exit 2; }
UNIT=/etc/systemd/system/lexavault.service
REPLAY_UNIT=/etc/systemd/system/lexavault-erase-replay.service
if [ "$mode" = apply ] && [ "$(id -u)" != 0 ]; then echo "SERVICE_REMOVE_REFUSED run --apply as root nothing was changed"; exit 2; fi
if [ ! -e "$UNIT" ]; then echo "SERVICE_CHECK unit=$UNIT NOT_INSTALLED (nothing to remove)"; exit 0; fi

# An erase replay in progress is left to finish: it is never cut off by a removal.
case "$(systemctl is-active lexavault-erase-replay.service 2>/dev/null)" in
  active|activating|deactivating) echo "SERVICE_REMOVE_REFUSED the erase replay is running; wait for it to end nothing was changed"; exit 2 ;;
esac
steps=()
systemctl is-active --quiet lexavault.service && steps+=("stop LexaVault (gracefully)"$'\t'"systemctl stop lexavault.service")
steps+=("LexaVault no longer starts with the machine"$'\t'"systemctl disable lexavault.service")
steps+=("remove the units"$'\t'"rm -f $UNIT $REPLAY_UNIT && systemctl daemon-reload && systemctl reset-failed lexavault.service lexavault-erase-replay.service 2>/dev/null; true")
count="${#steps[@]}"; i=0
for s in "${steps[@]}"; do i=$((i + 1)); echo "SERVICE_PLAN $i/$count ${s%%$'\t'*}: ${s#*$'\t'}"; done
if [ "$mode" = what-if ]; then echo "SERVICE_REMOVE_DRY_RUN steps=$count nothing was changed"; exit 0; fi
i=0
for s in "${steps[@]}"; do
  i=$((i + 1))
  if ! bash -c "${s#*$'\t'}"; then echo "SERVICE_REMOVE_FAILED step $i/$count ${s%%$'\t'*}"; exit 1; fi
done
echo "SERVICE_REMOVE_DONE steps=$count (the package, /etc/lexavault, the storage, the erase log, the logs and the account stay)"

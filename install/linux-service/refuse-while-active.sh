#!/bin/sh
# Refuses a start while another unit runs: LexaVault and its erase replay never run at the same time
# (docs/install/backup-and-restore.md). Used as ExecStartPre=+ by lexavault.service and lexavault-erase-replay.service.
#
#   refuse-while-active.sh <unit>
#
# "activating" covers a unit starting, and one waiting to be restarted by systemd: stop it first (systemctl stop).
state="$(systemctl is-active "$1" 2>/dev/null)"
case "$state" in
  active|activating|deactivating|reloading)
    echo "REFUSED: $1 is $state. Stop it first (systemctl stop $1); this start changed nothing." >&2
    exit 1 ;;
esac
exit 0

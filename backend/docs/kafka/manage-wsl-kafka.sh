#!/usr/bin/env bash
# Local migration helper, not a production service installer. Run as unkrail.
# This script never formats storage, restores backups, or starts Windows Kafka.
set -euo pipefail

runtime=/home/unkrail/kafka-runtime
kafka=/home/unkrail/apps/kafka_2.13-3.9.1
unit=palm-kafka.service
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export LOG_DIR="$runtime/logs"

fail() { printf 'ERROR: %s\n' "$*" >&2; exit 1; }
assert_own_unit() {
    local command
    command=$(systemctl --user show "$unit" --property=ExecStart --value)
    [[ "$command" == *"$kafka/bin/kafka-server-start.sh $runtime/config/server.properties"* ]] ||
        fail 'Unexpected service command; inspect it before changing this unit.'
}

[[ $(id -un) == unkrail ]] || fail 'Run with: wsl -d Ubuntu-24.04 -u unkrail'
case "${1:-status}" in
    start)
        [[ -x "$JAVA_HOME/bin/java" && -x "$kafka/bin/kafka-server-start.sh" ]] ||
            fail 'The verified Java/Kafka installation is missing.'
        [[ -f "$runtime/config/server.properties" && -f "$runtime/data/meta.properties" ]] ||
            fail 'Restored config/storage is missing. Do NOT run storage format.'
        [[ $(findmnt -n -o FSTYPE -T "$runtime/data") == ext4 ]] ||
            fail 'Kafka data must remain on the Linux ext4 filesystem.'
        if systemctl --user is-active --quiet "$unit"; then
            assert_own_unit
            printf 'Already running; use status for a protocol check.\n'
            exit 0
        fi
        [[ $(systemctl --user show "$unit" -p LoadState --value 2>/dev/null || true) == not-found ]] ||
            fail 'A stopped/failed unit still exists. Inspect systemctl status before retrying.'
        [[ -z $(ss -H -lnt '( sport = :9092 or sport = :9093 )') ]] ||
            fail 'Port 9092 or 9093 is occupied; do not start a second broker.'
        systemd-run --user --collect --unit="$unit" \
            --description='Local interview demo Kafka (WSL)' \
            --property=Restart=no --property=SuccessExitStatus=143 \
            --property=TimeoutStopSec=60 --property=SendSIGKILL=no \
            --property=UMask=0077 --property=WorkingDirectory="$runtime" \
            --setenv=JAVA_HOME="$JAVA_HOME" --setenv=LOG_DIR="$LOG_DIR" \
            --setenv='KAFKA_HEAP_OPTS=-Xms512m -Xmx1g' \
            --setenv='KAFKA_OPTS=-Djava.net.preferIPv4Stack=true' \
            "$kafka/bin/kafka-server-start.sh" "$runtime/config/server.properties"
        printf 'Startup requested, not yet a health assertion. Run status after startup.\n'
        ;;
    status)
        systemctl --user is-active --quiet "$unit" || fail 'Kafka unit is not active.'
        assert_own_unit
        systemctl --user show "$unit" -p ActiveState -p MainPID -p NRestarts -p ActiveEnterTimestamp
        timeout 20s "$kafka/bin/kafka-metadata-quorum.sh" --bootstrap-server localhost:9092 describe --status
        ;;
    stop)
        assert_own_unit
        systemctl --user stop "$unit"
        [[ -z $(ss -H -lnt '( sport = :9092 or sport = :9093 )') ]] ||
            fail 'A Kafka port remains open; inspect before restarting.'
        printf 'Kafka stopped. Data and backups preserved.\n'
        ;;
    *) fail 'Usage: bash manage-wsl-kafka.sh {start|status|stop}' ;;
esac

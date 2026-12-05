#!/usr/bin/env bash
# Windows Git Bash; set MYSQL_HOME, MAVEN_HOME, JAVA_HOME, MAVEN_SETTINGS and MAVEN_REPO.
# Creates a disposable loopback-only MySQL process. Does not connect to the application's DB.
set -euo pipefail
: "${MYSQL_HOME:?}" "${MAVEN_HOME:?}" "${JAVA_HOME:?}" "${MAVEN_SETTINGS:?}" "${MAVEN_REPO:?}"
module=$(cd "$(dirname "$0")" && pwd); root=$(cd "$module/../.." && pwd)
work=$(mktemp -d); workwin=$(cygpath -am "$work"); port=$(node -e "const s=require('net').createServer().listen(0,'127.0.0.1',()=>{console.log(s.address().port);s.close()})"); pass=$(node -e "console.log(require('crypto').randomBytes(24).toString('hex'))")
server=''; export MYSQL_PWD="$pass"
cleanup(){ if [[ -n "$server" ]]; then "$MYSQL_HOME/bin/mysqladmin.exe" --no-defaults -h127.0.0.1 -P"$port" -uroot shutdown >/dev/null 2>&1 || kill "$server" 2>/dev/null || true; wait "$server" || true; fi; if [[ -d "$work" && -f "$work/.expert-test" ]]; then rm -rf -- "$work"; fi; }; touch "$work/.expert-test"; trap cleanup EXIT
"$MYSQL_HOME/bin/mysqld.exe" --no-defaults --initialize-insecure --basedir="$(cygpath -am "$MYSQL_HOME")" --datadir="$workwin/data" --log-error="$workwin/init.log"
printf "ALTER USER 'root'@'localhost' IDENTIFIED BY '%s';\n" "$pass" > "$work/init.sql"
"$MYSQL_HOME/bin/mysqld.exe" --no-defaults --basedir="$(cygpath -am "$MYSQL_HOME")" --datadir="$workwin/data" --bind-address=127.0.0.1 --mysqlx=OFF --port="$port" --init-file="$workwin/init.sql" --log-error="$workwin/server.log" & server=$!
ready=0; for i in {1..80}; do if "$MYSQL_HOME/bin/mysql.exe" --no-defaults -h127.0.0.1 -P"$port" -uroot -N -e 'select version()' 2>/dev/null; then ready=1; break; fi; node -e 'setTimeout(()=>{},250)'; done; [[ "$ready" = 1 ]]
export EXPERT_ISOLATED_MYSQL_PORT="$port" EXPERT_ISOLATED_MYSQL_PASSWORD="$pass"
"$MAVEN_HOME/bin/mvn" -B -ntp -s "$MAVEN_SETTINGS" "-Dmaven.repo.local=$MAVEN_REPO" -f "$root/pom.xml" -pl :jeecg-module-business -am -DskipTests=false -Dtest=BusinessWorkflowTest,ExpertWorkflowTest -Dsurefire.failIfNoSpecifiedTests=false test "$@"

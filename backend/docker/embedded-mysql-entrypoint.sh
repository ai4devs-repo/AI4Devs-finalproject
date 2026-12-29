#!/bin/sh
# Arranca un MySQL local dentro del contenedor y luego la API (entorno de evaluacion en Vercel).
# Los datos son efimeros: Flyway recrea esquema y semillas en cada arranque en frio.
set -eu

# Sin EMBEDDED_DB=true (docker compose, Aiven) se usa la base configurada por DB_URL/DB_USER/DB_PASSWORD.
if [ "${EMBEDDED_DB:-false}" != "true" ]; then
  exec setpriv --reuid=app --regid=app --init-groups java -jar /app/app.jar
fi

DATADIR=/var/lib/mysql-embedded
DB_NAME=prestalab

mkdir -p "$DATADIR" /var/run/mysqld
chown -R mysql:mysql "$DATADIR" /var/run/mysqld

mysqld --initialize-insecure --user=mysql --datadir="$DATADIR" --log-error-verbosity=1
mysqld --user=mysql --datadir="$DATADIR" --bind-address=127.0.0.1 --port=3306 \
  --socket=/var/run/mysqld/mysqld.sock --mysqlx=OFF --skip-name-resolve \
  --performance-schema=OFF --innodb-buffer-pool-size=96M --max-connections=40 \
  --character-set-server=utf8mb4 --default-time-zone=-05:00 &

i=0
until mysql --protocol=socket -S /var/run/mysqld/mysqld.sock -uroot -e "SELECT 1" >/dev/null 2>&1; do
  i=$((i + 1))
  [ "$i" -gt 90 ] && { echo "MySQL embebido no arranco" >&2; exit 1; }
  sleep 1
done

mysql_tzinfo_to_sql /usr/share/zoneinfo 2>/dev/null | mysql --protocol=socket -S /var/run/mysqld/mysqld.sock -uroot mysql

APP_DB_PASSWORD="$(head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n')"
mysql --protocol=socket -S /var/run/mysqld/mysqld.sock -uroot <<SQL
CREATE DATABASE IF NOT EXISTS ${DB_NAME} CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS 'prestalab'@'127.0.0.1' IDENTIFIED BY '${APP_DB_PASSWORD}';
GRANT ALL ON ${DB_NAME}.* TO 'prestalab'@'127.0.0.1';
SQL

export DB_URL="jdbc:mysql://127.0.0.1:3306/${DB_NAME}?sslMode=DISABLED&allowPublicKeyRetrieval=true&connectionTimeZone=America/Bogota&forceConnectionTimeZoneToSession=true"
export DB_USER=prestalab
export DB_PASSWORD="$APP_DB_PASSWORD"

exec setpriv --reuid=app --regid=app --init-groups java -jar /app/app.jar

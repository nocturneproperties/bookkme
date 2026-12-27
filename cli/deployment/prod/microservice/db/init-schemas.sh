for schema in "${SERVICE_DB_SCHEMA}" "${SERVICE_DB_SCHEMA}_short_retention"; do
  docker_process_sql <<-EOSQL
	GRANT ALL PRIVILEGES ON \`${schema}\`.* TO '${MARIADB_USER}'@'%';
	EOSQL
done

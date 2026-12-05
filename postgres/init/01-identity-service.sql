-- Postgres has no CREATE DATABASE IF NOT EXISTS, and CREATE DATABASE cannot run inside an IF block.
-- Each SELECT returns the CREATE command only if it is missing, and \gexec runs it.

SELECT 'CREATE USER "app-identity-service" WITH PASSWORD ''secret'''
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'app-identity-service')\gexec

SELECT 'CREATE DATABASE identity OWNER "app-identity-service"'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'identity')\gexec

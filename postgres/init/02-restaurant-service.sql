-- Postgres has no CREATE DATABASE IF NOT EXISTS, and CREATE DATABASE cannot run inside an IF block.
-- Each SELECT returns the CREATE command only if it is missing, and \gexec runs it.

SELECT 'CREATE USER "app-restaurant-service" WITH PASSWORD ''secret'''
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'app-restaurant-service')\gexec

SELECT 'CREATE DATABASE restaurant OWNER "app-restaurant-service"'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'restaurant')\gexec


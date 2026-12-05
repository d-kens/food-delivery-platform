SELECT 'CREATE USER "app-identity-service" WITH PASSWORD ''secret'''
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'app-identity-service')\gexec

SELECT 'CREATE DATABASE identity OWNER "app-identity-service"'
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = 'identity')\gexec

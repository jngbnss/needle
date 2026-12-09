#!/bin/sh
set -eu

if [ "$(psql -Atc "SELECT count(*) FROM pg_database WHERE datname = 'needle_demo_chat'")" = 0 ]; then
  createdb --owner=ai_user needle_demo_chat
fi
export PGDATABASE=needle_demo_chat
psql -v ON_ERROR_STOP=1 -c 'CREATE EXTENSION IF NOT EXISTS vector; CREATE SCHEMA IF NOT EXISTS ai AUTHORIZATION ai_user;'
if [ "$(psql -Atc "SELECT to_regclass('ai.document_chunks') IS NOT NULL")" = f ]; then
  { echo 'SET ROLE ai_user;'; cat /demo/schema.sql; } | psql -v ON_ERROR_STOP=1
fi
psql -v ON_ERROR_STOP=1 -c 'GRANT SELECT, INSERT, UPDATE, DELETE ON ai.document_chunks TO ai_user; GRANT USAGE, SELECT ON SEQUENCE ai.document_chunks_id_seq TO ai_user;'

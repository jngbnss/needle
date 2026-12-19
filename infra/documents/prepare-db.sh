#!/bin/sh
set -eu

if [ "$(psql -Atc "SELECT count(*) FROM pg_database WHERE datname = 'needle_documents_uploads'")" = 0 ]; then
  createdb --owner=ai_user needle_documents_uploads
fi
export PGDATABASE=needle_documents_uploads
psql -v ON_ERROR_STOP=1 -c 'CREATE EXTENSION IF NOT EXISTS vector; CREATE SCHEMA IF NOT EXISTS ai AUTHORIZATION ai_user;'
{ echo 'SET ROLE ai_user;'; cat /documents/schema.sql; } | psql -v ON_ERROR_STOP=1

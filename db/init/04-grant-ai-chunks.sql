-- 신규 DB 초기화와 기존 DB 권한 보정에 모두 사용할 수 있다.
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE ai.document_chunks TO ai_user;
GRANT USAGE, SELECT ON SEQUENCE ai.document_chunks_id_seq TO ai_user;

import os
import unittest
from unittest.mock import AsyncMock, patch
from fastapi.testclient import TestClient
from app.main import create_app
from app.services.document_searcher import relevance_limit
from app.services.uploaded_indexer import DocumentPurged

TOKEN="tools-test-token-"+"x"*32
class ToolsApiTests(unittest.TestCase):
    def setUp(self):
        with patch.dict(os.environ,{"ENABLE_DOCUMENT_INDEXING":"true","ENABLE_INTERNAL_CHAT":"false",
            "ENABLE_DEV_CHAT":"false","AI_SERVICE_TOKEN":TOKEN,"DOCUMENT_INDEX_DATABASE_URL":"dbname=needle_documents_unit"}):
            self.client=TestClient(create_app(warm_models=False))
        self.addCleanup(self.client.close)
        self.payload={"question":"질문","allowedDocuments":[{"documentId":1,"documentVersion":2}],"requestId":"search-1"}
    def post(self,path,payload,token=TOKEN):
        return self.client.post("/api/v1/documents/"+path,json=payload,headers={"X-AI-Service-Token":token})
    def test_auth_precedes_parsing_and_257_refs_rejected(self):
        self.assertEqual(self.post("search",{},"wrong").status_code,401)
        self.payload["allowedDocuments"]=[{"documentId":i+1,"documentVersion":1} for i in range(257)]
        self.assertEqual(self.post("search",self.payload).status_code,400)
    def test_candidates_return_only_ids_and_scores(self):
        chunk={"document_id":1,"document_version":2,"distance":0.1,"chunk_text":"private body"}
        with patch("app.internal_document_tools.search_uploaded_documents",AsyncMock(return_value=[chunk])) as search:
            result=self.post("search",self.payload)
        self.assertEqual(result.status_code,200,result.text)
        self.assertNotIn("private",result.text)
        self.assertEqual(result.json()["candidates"],[{"documentId":1,"documentVersion":2,"distance":0.1}])
        self.assertEqual(search.await_args.args[3],self.payload["allowedDocuments"])
    def test_empty_evidence_and_purge_idempotent_response(self):
        with patch("app.internal_document_tools.search_uploaded_documents",AsyncMock(return_value=[])):
            self.assertEqual(self.post("search",self.payload).json()["candidates"],[])
        with patch("app.internal_document_tools.purge_uploaded_document",AsyncMock()) as purge:
            payload={"documentId":1,"requestId":"purge-1"}
            for _ in range(2):
                self.assertEqual(self.post("purge",payload).json(),payload)
            self.assertEqual(purge.await_count,2)
    def test_purge_failure_does_not_leak_secrets(self):
        with patch("app.internal_document_tools.purge_uploaded_document",AsyncMock(side_effect=RuntimeError("secret"))):
            response=self.post("purge",{"documentId":1,"requestId":"purge-1"})
        self.assertEqual(response.status_code,503)
        self.assertNotIn("secret",response.text)
    def test_docx_text_allowed_and_purged_document_rejected(self):
        payload={"documentId":1,"documentVersion":2,"filename":"guide.docx","content":"추출된 본문","requestId":"index-1"}
        with patch("app.internal_index.index_document_content",AsyncMock(return_value=1)):
            self.assertEqual(self.post("index",payload).status_code,200)
        with patch("app.internal_index.index_document_content",AsyncMock(side_effect=DocumentPurged())):
            self.assertEqual(self.post("index",payload).status_code,410)
    def test_invalid_relevance_settings_fail_closed(self):
        for value in ("nan","inf","-1","2.1","invalid"):
            with patch.dict(os.environ,{"AI_MAX_COSINE_DISTANCE":value}):
                with self.assertRaises(ValueError): relevance_limit()

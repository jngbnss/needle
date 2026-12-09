import unittest
from unittest.mock import AsyncMock, patch

import psycopg
from fastapi.testclient import TestClient
from psycopg.conninfo import conninfo_to_dict

from app.database import get_database_url
from app.main import app


class DatabaseConfigurationTests(unittest.TestCase):
    def test_reads_environment_and_preserves_special_password_characters(self):
        with patch.dict("os.environ", {
            "PGHOST": "postgres", "PGPORT": "5432", "PGDATABASE": "ai_onboarding",
            "PGUSER": "ai_user", "PGPASSWORD": "test@:/ 'password",
        }, clear=True):
            config = conninfo_to_dict(get_database_url())
        self.assertEqual(config["host"], "postgres")
        self.assertEqual(config["user"], "ai_user")
        self.assertEqual(config["dbname"], "ai_onboarding")
        self.assertEqual(config["password"], "test@:/ 'password")

    def test_missing_configuration_fails_without_exposing_password(self):
        with patch.dict("os.environ", {"PGPASSWORD": "private"}, clear=True):
            with self.assertRaises(ValueError) as error:
                get_database_url()
        self.assertNotIn("private", str(error.exception))

    def test_database_health_success(self):
        with patch("app.main.check_database_connection", new_callable=AsyncMock):
            response = TestClient(app).get("/health/db")
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json(), {"status": "ok"})

    def test_database_health_failure_hides_connection_details(self):
        with patch("app.main.check_database_connection", new_callable=AsyncMock,
                   side_effect=psycopg.OperationalError("secret connection info")):
            response = TestClient(app).get("/health/db")
        self.assertEqual(response.status_code, 503)
        self.assertNotIn("secret", response.text)

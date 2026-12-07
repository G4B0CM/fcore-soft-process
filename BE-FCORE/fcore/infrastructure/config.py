"""Configuración del backend leída del entorno, en un solo lugar.

Ningún secreto tiene valor por defecto: si falta, el proceso falla al usarlo con un
mensaje claro, en lugar de arrancar con una clave conocida. Los valores que no son
secretos (host, puerto, nombre de la base) sí tienen defaults de desarrollo local.

Variables: ver BE-FCORE/.env.example.
"""
import os
import secrets

from dotenv import load_dotenv

load_dotenv()


class ConfigError(RuntimeError):
    """Falta una variable de entorno obligatoria."""


def _required(name: str) -> str:
    value = os.getenv(name, "").strip()
    if not value:
        raise ConfigError(
            f"Falta la variable de entorno {name}. "
            "Defínela en BE-FCORE/.env (plantilla: BE-FCORE/.env.example)."
        )
    return value


def database_url() -> str:
    user = os.getenv("POSTGRES_USER", "fcore_user")
    password = _required("POSTGRES_PASSWORD")
    host = os.getenv("POSTGRES_HOST", "localhost")
    port = os.getenv("POSTGRES_PORT", "5432")
    name = os.getenv("POSTGRES_DB", "fcore_db")
    return f"postgresql://{user}:{password}@{host}:{port}/{name}"


def jwt_secret_key() -> str:
    return _required("SECRET_KEY")


def cors_origins() -> list[str]:
    """Orígenes permitidos, separados por comas. Por defecto, el frontend local."""
    raw = os.getenv("CORS_ORIGINS", "http://localhost:3000,http://127.0.0.1:3000")
    return [origin.strip() for origin in raw.split(",") if origin.strip()]


def seed_admin_password() -> tuple[str, bool]:
    """Clave del administrador inicial.

    Devuelve (clave, generada). Si SEED_ADMIN_PASSWORD no está definida se genera una
    aleatoria, que se muestra una sola vez en el log del seed.
    """
    value = os.getenv("SEED_ADMIN_PASSWORD", "").strip()
    if value:
        return value, False
    return secrets.token_urlsafe(16), True

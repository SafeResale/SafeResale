"""Run with mongod on PATH or set MONGOD to the local executable."""
import os
import shutil
import socket
import subprocess

import pytest



@pytest.fixture(scope="module")
def mongo_port(tmp_path_factory):
    binary = os.getenv("MONGOD") or shutil.which("mongod")
    if not binary:
        pytest.skip("local mongod required")
    directory = tmp_path_factory.mktemp("kyc")
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]
    proc = subprocess.Popen([
        binary, "--dbpath", str(directory), "--bind_ip", "127.0.0.1", "--port", str(port),
        "--logpath", str(directory / "mongo.log"), "--wiredTigerCacheSizeGB", "0.25",
    ])
    try:
        yield port
    finally:
        proc.terminate()
        proc.wait(timeout=15)

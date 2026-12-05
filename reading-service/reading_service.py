#!/usr/bin/env python3
"""LexaVault reading service (task 0218): reads one page image and returns its words with places and confidence.

It runs beside LexaVault on the same machine, as Ollama does. LexaVault uses it only when its platform setting
securedoc.reading.engine is PYTHON (ours, not a customer setting); if the service is down or answers badly, LexaVault
reads that page the standard way and logs it. The contract is docs/architecture/READING-SERVICE-CONTRACT.md.

Standard library only. The engine here is a pass-through: it runs Tesseract exactly as LexaVault's standard reading
does, so both paths can be compared word for word. Other engines come with task 0219's pick.

    python reading_service.py [--host 127.0.0.1] [--port 8765] [--tesseract tesseract] [--timeout 60]

Nothing about a page is logged or kept: no text, no image on disk (the image goes to Tesseract on its standard input).
"""
from __future__ import annotations

import argparse
import json
import logging
import os
import subprocess
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

CONTRACT = "1"
MAX_IMAGE_BYTES = 40 * 1024 * 1024
LANGUAGE_CHARS = set("abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_+")
# Tesseract's own page modes for a page reading and a sparse-text reading (LexaVault's psm and 11).
DEFAULT_PAGE_PSM = 3
SPARSE_PSM = 11

log = logging.getLogger("reading-service")


class ReadingError(Exception):
    """A failure with an HTTP status and a code. The code is all the answer says: never page text."""

    def __init__(self, status: int, code: str):
        super().__init__(code)
        self.status = status
        self.code = code


def image_kind(data: bytes) -> str | None:
    if data.startswith(b"\x89PNG\r\n\x1a\n"):
        return "png"
    if data.startswith(b"\xff\xd8\xff"):
        return "jpeg"
    return None


def png_size(data: bytes) -> tuple[int, int] | None:
    """Width and height from a PNG's IHDR chunk."""
    if image_kind(data) != "png" or len(data) < 24 or data[12:16] != b"IHDR":
        return None
    return int.from_bytes(data[16:20], "big"), int.from_bytes(data[20:24], "big")


def words_from_tsv(tsv: str) -> list[dict]:
    """Tesseract's word rows (level 5) with text, in Tesseract's order, as the contract's words."""
    words = []
    for line in tsv.splitlines()[1:]:
        cols = line.split("\t", 11)
        if len(cols) < 12 or cols[0] != "5" or not cols[11].strip():
            continue
        try:
            block, paragraph, line_no, word, left, top, width, height = (int(c) for c in cols[2:10])
            confidence = float(cols[10])
        except ValueError:
            continue
        words.append({"block": block, "paragraph": paragraph, "line": line_no, "word": word,
                      "left": left, "top": top, "width": width, "height": height,
                      "confidence": confidence, "text": cols[11].strip()})
    return words


class TesseractPassThrough:
    """Reads a page exactly as LexaVault's standard reading: Tesseract, the language and page mode given, TSV."""

    name = "tesseract-passthrough"

    def __init__(self, executable: str, timeout: float):
        self.executable = executable
        self.timeout = timeout
        self._version = None

    def version(self) -> str:
        if self._version is None:
            try:
                out = subprocess.run([self.executable, "--version"], capture_output=True, timeout=10)
            except (OSError, subprocess.TimeoutExpired) as e:
                raise ReadingError(503, "ENGINE_NOT_READY") from e
            first = (out.stdout or out.stderr).decode("utf-8", "replace").splitlines()
            if out.returncode != 0 or not first:
                raise ReadingError(503, "ENGINE_NOT_READY")
            self._version = first[0].strip()
        return self._version

    def read(self, image: bytes, language: str, psm: int) -> list[dict]:
        command = [self.executable, "stdin", "stdout", "-l", language, "--psm", str(psm), "tsv"]
        try:
            out = subprocess.run(command, input=image, capture_output=True, timeout=self.timeout)
        except subprocess.TimeoutExpired as e:
            raise ReadingError(504, "ENGINE_TIMEOUT") from e
        except OSError as e:
            raise ReadingError(503, "ENGINE_NOT_READY") from e
        if out.returncode != 0:
            # stderr can echo the input: it is not logged.
            raise ReadingError(500, "ENGINE_FAILED")
        return words_from_tsv(out.stdout.decode("utf-8", "replace"))


class Service:
    def __init__(self, engine, max_reads: int, wait_seconds: float = 30.0):
        self.engine = engine
        self.slots = threading.BoundedSemaphore(max_reads)
        # A read over the limit waits for a free slot this long (design chat 5 Dec 07:46): the limit bounds the CPU
        # and never changes what is read. BUSY only when the wait runs out.
        self.wait_seconds = max(0.0, wait_seconds)

    def health(self) -> dict:
        return {"status": "ok", "contract": CONTRACT, "engine": self.engine.name,
                "engineVersion": self.engine.version()}

    def read(self, query: dict, content_type: str, body: bytes) -> dict:
        kind = image_kind(body)
        if kind is None or content_type.split(";")[0].strip().lower() not in ("image/png", "image/jpeg"):
            raise ReadingError(400, "UNREADABLE_IMAGE")
        mode = query.get("mode", ["page"])[0]
        if mode not in ("page", "sparse"):
            raise ReadingError(400, "BAD_REQUEST")
        language = query.get("language", ["eng"])[0]
        if not language or not set(language) <= LANGUAGE_CHARS:
            raise ReadingError(400, "BAD_REQUEST")
        try:
            psm = int(query.get("psm", [DEFAULT_PAGE_PSM])[0]) if mode == "page" else SPARSE_PSM
        except ValueError as e:
            raise ReadingError(400, "BAD_REQUEST") from e
        if not 0 <= psm <= 13:
            raise ReadingError(400, "BAD_REQUEST")
        size = png_size(body)
        if not self.slots.acquire(timeout=self.wait_seconds):
            raise ReadingError(503, "BUSY")
        try:
            version = self.engine.version()
            words = self.engine.read(body, language, psm)
        finally:
            self.slots.release()
        answer = {"contract": CONTRACT, "engine": self.engine.name, "engineVersion": version, "mode": mode,
                  "words": words}
        if size:
            answer["width"], answer["height"] = size
        return answer


def handler_for(service: Service):
    class Handler(BaseHTTPRequestHandler):
        server_version = "lexavault-reading/" + CONTRACT
        sys_version = ""

        def _send(self, status: int, body: dict):
            data = json.dumps(body).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def _fail(self, error: ReadingError):
            self._send(error.status, {"contract": CONTRACT, "error": error.code})

        def do_GET(self):
            if urlparse(self.path).path != "/v1/health":
                self._fail(ReadingError(404, "NOT_FOUND"))
            else:
                try:
                    self._send(200, service.health())
                except ReadingError as e:
                    self._send(e.status, {"status": "not ready", "contract": CONTRACT, "error": e.code})

        def do_POST(self):
            url = urlparse(self.path)
            try:
                if url.path != "/v1/read":
                    raise ReadingError(404, "NOT_FOUND")
                try:
                    length = int(self.headers.get("Content-Length", ""))
                except ValueError as e:
                    raise ReadingError(411, "LENGTH_REQUIRED") from e
                if length <= 0:
                    raise ReadingError(400, "UNREADABLE_IMAGE")
                if length > MAX_IMAGE_BYTES:
                    raise ReadingError(413, "IMAGE_TOO_LARGE")
                body = self.rfile.read(length)
                self._send(200, service.read(parse_qs(url.query), self.headers.get("Content-Type", ""), body))
            except ReadingError as e:
                if e.status == 413:
                    self.close_connection = True
                self._fail(e)
            except Exception as e:  # noqa: BLE001 - an unexpected failure answers 500 with a code, nothing else
                # Its type only: a message or a trace can hold page text.
                log.error("unexpected failure type=%s", type(e).__name__)
                self._fail(ReadingError(500, "ENGINE_FAILED"))

        def log_message(self, fmt, *args):
            # Method, path without its query, status and time only.
            log.info("%s %s %s", self.command, urlparse(self.path).path, args[1] if len(args) > 1 else "")

    return Handler


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description="LexaVault reading service (contract %s)" % CONTRACT)
    parser.add_argument("--host", default=os.environ.get("READING_HOST", "127.0.0.1"))
    parser.add_argument("--port", type=int, default=int(os.environ.get("READING_PORT", "8765")))
    parser.add_argument("--tesseract", default=os.environ.get("READING_TESSERACT", "tesseract"))
    parser.add_argument("--timeout", type=float, default=float(os.environ.get("READING_TIMEOUT_SECONDS", "60")))
    parser.add_argument("--max-reads", type=int, default=int(os.environ.get("READING_MAX_READS", "4")),
                        help="pages read at once; more wait for a free slot")
    parser.add_argument("--wait-seconds", type=float, default=float(os.environ.get("READING_WAIT_SECONDS", "30")),
                        help="how long a page waits for a free slot before 503 BUSY; keep it and a page's reading "
                             "under LexaVault's OCR timeout (60 s by default)")
    args = parser.parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    service = Service(TesseractPassThrough(args.tesseract, args.timeout), max(1, args.max_reads), args.wait_seconds)
    server = ThreadingHTTPServer((args.host, args.port), handler_for(service))
    log.info("reading service on %s:%d, engine %s, contract %s", args.host, args.port, service.engine.name, CONTRACT)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    sys.exit(main())

#!/usr/bin/env python3
"""LexaVault reading service (task 0218): reads one page image and returns its words with places and confidence.

It runs beside LexaVault on the same machine, as Ollama does. LexaVault uses it only when its platform setting
securedoc.reading.engine is PYTHON (ours, not a customer setting); if the service is down or answers badly, LexaVault
reads that page the standard way and logs it. The contract is docs/architecture/READING-SERVICE-CONTRACT.md.

Two engines. The default is a pass-through: it runs Tesseract exactly as LexaVault's standard reading does, so both
paths can be compared word for word (standard library only). `--engine doctr` (task 0224, 0219's pick) reads a page
with docTR and a sparse page with Tesseract's mode 11; it needs torch, torchvision and python-doctr
(requirements-doctr.txt) and the pinned model files (fetched once with --fetch-models, never at run time).

    python reading_service.py [--host 127.0.0.1] [--port 8765] [--tesseract tesseract] [--timeout 60]
                              [--engine tesseract-passthrough|doctr] [--models DIR] [--device cpu|cuda]
    python reading_service.py --fetch-models [--models DIR]

Nothing about a page is logged or kept: no text, no image on disk (the image goes to Tesseract on its standard input).
"""
from __future__ import annotations

import argparse
import json
import logging
import os
import socket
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


    def read_mode(self, image: bytes, language: str, psm: int, mode: str) -> list[dict]:
        return self.read(image, language, psm)


# --------------------------------------------------------------------------------------- docTR engine (task 0224)

# The two released docTR models the engine reads with, pinned by file name, size and SHA-256. They are fetched once at
# install time (--fetch-models) and never downloaded while the service runs.
DOCTR_MODELS = {
    "detection": {"file": "fast_base-688a8b34.pt", "bytes": 65814772,
                  "sha256": "688a8b3489e9f5d0290c476c6272ec3b18de3ee646c8a0dc158203b1a9c62ace",
                  "url": "https://doctr-static.mindee.com/models?id=v0.8.1/fast_base-688a8b34.pt&src=0"},
    "recognition": {"file": "crnn_vgg16_bn-0417f351.pt", "bytes": 63303144,
                    "sha256": "0417f3511f5c75369bdcbe06539853b9c2d170aa3baceb2acc454c775ddac087",
                    "url": "https://doctr-static.mindee.com/models?id=v0.12.0/crnn_vgg16_bn-0417f351.pt&src=0"},
}
DOCTR_VERSION = "1.2.0"
# Pages taken at once. The pass-through runs a Tesseract per page; docTR reads one page at a time and the others wait
# in line, so it takes more: LexaVault reads several pages in parallel, and a page answered BUSY is read the standard
# way (seen in round 9's first python run with 4: 45 of 210 reads). 16 pages at about 1 s each stay inside the timeout.
DEFAULT_MAX_READS = 4
DOCTR_MAX_READS = 16


def sha256_of(path: str) -> str:
    import hashlib
    digest = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def pinned_model_paths(models_dir: str) -> dict:
    """The pinned model files in models_dir, each checked by size and SHA-256; ENGINE_NOT_READY otherwise."""
    paths = {}
    for role, pin in DOCTR_MODELS.items():
        path = os.path.join(models_dir, pin["file"])
        if not os.path.isfile(path) or os.path.getsize(path) != pin["bytes"] or sha256_of(path) != pin["sha256"]:
            log.error("docTR model missing or not the pinned file role=%s", role)
            raise ReadingError(503, "ENGINE_NOT_READY")
        paths[role] = path
    return paths


def fetch_models(models_dir: str) -> int:
    """Install step: download the pinned model files once into models_dir, each checked before it is kept."""
    import urllib.request
    os.makedirs(models_dir, exist_ok=True)
    for role, pin in DOCTR_MODELS.items():
        target = os.path.join(models_dir, pin["file"])
        if os.path.isfile(target) and sha256_of(target) == pin["sha256"]:
            print("%s: %s already in place" % (role, pin["file"]))
            continue
        part = target + ".part"
        with urllib.request.urlopen(pin["url"], timeout=120) as answer, open(part, "wb") as out:
            for block in iter(lambda: answer.read(1 << 20), b""):
                out.write(block)
        if sha256_of(part) != pin["sha256"]:
            os.remove(part)
            print("%s: the download is not the pinned file; nothing kept" % role, file=sys.stderr)
            return 1
        os.replace(part, target)
        print("%s: %s fetched and checked" % (role, pin["file"]))
    return 0


def clean_word(text: str) -> str:
    """One word for the contract: no tab or line break in it."""
    return " ".join(str(text).split())


def words_from_doctr(page: dict, width: int, height: int) -> list[dict]:
    """docTR's exported page (blocks, lines, words; boxes from 0 to 1, confidence from 0 to 1) as the contract's
    words: pixels of the image sent, confidence on Tesseract's 0 to 100 scale, numbered block, line and word as docTR
    orders them (one paragraph per block)."""
    words = []
    for b, block in enumerate(page.get("blocks", []), start=1):
        for li, line in enumerate(block.get("lines", []), start=1):
            for wi, word in enumerate(line.get("words", []), start=1):
                text = clean_word(word.get("value", ""))
                if not text:
                    continue
                (x0, y0), (x1, y1) = word["geometry"]
                left = min(max(0, round(x0 * width)), width)
                top = min(max(0, round(y0 * height)), height)
                right = min(max(left, round(x1 * width)), width)
                bottom = min(max(top, round(y1 * height)), height)
                confidence = word.get("confidence")
                words.append({"block": b, "paragraph": 1, "line": li, "word": wi, "left": left, "top": top,
                              "width": right - left, "height": bottom - top,
                              "confidence": -1 if confidence is None else round(float(confidence) * 100, 2),
                              "text": text})
    return words


class DoctrWithTesseractSparse:
    """docTR (the pinned fast_base detection and crnn_vgg16_bn recognition models) for a page reading; Tesseract's
    sparse-text mode (11), run as the pass-through engine runs it, for a sparse reading (task 0219's pick, 0224).

    Built in full at start-up: a model missing, not the pinned file, or a device not there leaves the engine not ready
    (every call answers 503 ENGINE_NOT_READY, so LexaVault reads those pages the standard way). One page at a time
    goes through docTR; a page over the timeout answers 504 ENGINE_TIMEOUT."""

    name = "doctr+tesseract-sparse"

    def __init__(self, models_dir: str, device: str, sparse: TesseractPassThrough, timeout: float, load=None):
        import concurrent.futures
        self.sparse = sparse
        self.timeout = timeout
        self.device = device
        self._worker = concurrent.futures.ThreadPoolExecutor(max_workers=1, thread_name_prefix="doctr")
        self._predictor = None
        self._error = None
        try:
            self._predictor = (load or load_doctr)(pinned_model_paths(models_dir), device)
        except ReadingError as e:
            self._error = e
        except Exception as e:  # noqa: BLE001 - a broken install answers not ready; its type only is logged
            log.error("docTR engine not ready type=%s", type(e).__name__)
            self._error = ReadingError(503, "ENGINE_NOT_READY")

    def version(self) -> str:
        if self._error is not None:
            raise self._error
        return "doctr %s fast_base-688a8b34 crnn_vgg16_bn-0417f351 %s; sparse %s" % (
            DOCTR_VERSION, self.device, self.sparse.version())

    def read(self, image: bytes, language: str, psm: int) -> list[dict]:
        return self.read_mode(image, language, psm, "page")

    def read_mode(self, image: bytes, language: str, psm: int, mode: str) -> list[dict]:
        import concurrent.futures
        if self._error is not None:
            raise self._error
        if mode == "sparse":
            return self.sparse.read(image, language, SPARSE_PSM)
        future = self._worker.submit(self._page, image)
        try:
            return future.result(timeout=self.timeout)
        except concurrent.futures.TimeoutError as e:
            raise ReadingError(504, "ENGINE_TIMEOUT") from e

    def _page(self, image: bytes) -> list[dict]:
        from doctr.io import DocumentFile
        try:
            pages = DocumentFile.from_images(image)
        except Exception as e:  # noqa: BLE001 - not an image docTR can open
            raise ReadingError(400, "UNREADABLE_IMAGE") from e
        height, width = pages[0].shape[:2]
        try:
            exported = self._predictor(pages[:1]).export()
        except Exception as e:  # noqa: BLE001 - its type only (Service logs nothing about the page)
            log.error("docTR failed type=%s", type(e).__name__)
            raise ReadingError(500, "ENGINE_FAILED") from e
        return words_from_doctr(exported["pages"][0], width, height)


def load_doctr(paths: dict, device: str):
    """The OCR predictor from the pinned local files only: no pretrained download, no backbone download."""
    import torch
    from doctr.models import crnn_vgg16_bn, fast_base, ocr_predictor
    from doctr.models.detection.fast import reparameterize
    if device == "cuda" and not torch.cuda.is_available():
        log.error("docTR engine not ready: device cuda is not available")
        raise ReadingError(503, "ENGINE_NOT_READY")
    detection = fast_base(pretrained=False, pretrained_backbone=False)
    detection.from_pretrained(paths["detection"])
    recognition = crnn_vgg16_bn(pretrained=False, pretrained_backbone=False)
    recognition.from_pretrained(paths["recognition"])
    predictor = ocr_predictor(det_arch=reparameterize(detection), reco_arch=recognition, pretrained=False)
    predictor.eval()
    return predictor.cuda() if device == "cuda" else predictor


class Service:
    def __init__(self, engine, max_reads: int, wait_seconds: float = 30.0, cleanup_steps=None, cleaner=None,
                 regions=None):
        self.engine = engine
        # Task 0295: the table-cell source (page_regions.DoclingRegions) when started with --regions docling, else None.
        self.regions = regions
        # Task 0266: the clean-up steps a request with cleanup=on gets (image_cleanup.STEPS unless --clean-up-steps),
        # and the cleaner (image_cleanup.clean, imported on the first request that asks; a test gives its own).
        self.cleanup_steps = tuple(cleanup_steps) if cleanup_steps is not None else None
        self.cleaner = cleaner
        self.slots = threading.BoundedSemaphore(max_reads)
        # A read over the limit waits for a free slot this long (design chat 5 Dec 07:46): the limit bounds the CPU
        # and never changes what is read. BUSY only when the wait runs out.
        self.wait_seconds = max(0.0, wait_seconds)

    def health(self) -> dict:
        answer = {"status": "ok", "contract": CONTRACT, "engine": self.engine.name,
                  "engineVersion": self.engine.version()}
        answer["regions"] = self.regions.name if self.regions is not None else "off"
        return answer

    def page_regions(self, content_type: str, body: bytes) -> dict:
        """Task 0295: a one-page PDF's table cells (boxes, rows, columns, header flags; never text). 404 REGIONS_OFF
        when the service was started without --regions."""
        if self.regions is None:
            raise ReadingError(404, "REGIONS_OFF")
        if content_type.split(";")[0].strip().lower() != "application/pdf" or not body.startswith(b"%PDF-"):
            raise ReadingError(400, "NOT_A_PDF")
        if not self.slots.acquire(timeout=self.wait_seconds):
            raise ReadingError(503, "BUSY")
        try:
            cells = self.regions.cells(body)
        finally:
            self.slots.release()
        return {"contract": CONTRACT, "regions": self.regions.name, "regionsVersion": self.regions.version(),
                "cells": cells}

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
        # Task 0266: cleanup=on (LexaVault's internal switch securedoc.reading.python.clean-up) cleans the page first.
        cleanup = query.get("cleanup", ["off"])[0]
        if cleanup not in ("on", "off"):
            raise ReadingError(400, "BAD_REQUEST")
        # Text printed sideways is read again turned (LexaVault's securedoc.reading.python.turned-text); page mode only.
        turned = query.get("turned", ["off"])[0]
        if turned not in ("on", "off"):
            raise ReadingError(400, "BAD_REQUEST")
        size = png_size(body)
        if not self.slots.acquire(timeout=self.wait_seconds):
            raise ReadingError(503, "BUSY")
        steps = []
        try:
            version = self.engine.version()
            cleaned = self._cleaned(body) if cleanup == "on" else None
            if cleaned is False:
                cleanup = "failed"
                cleaned = None
            # Task 0224: an engine that reads a sparse page another way is told the mode.
            image = cleaned.png if cleaned is not None else body
            words = (self.engine.read_mode(image, language, psm, mode) if hasattr(self.engine, "read_mode")
                     else self.engine.read(image, language, psm))
            if cleaned is not None:
                # Task 0266: every box back on the page that was sent (redaction is drawn on the original).
                words = cleaned.words_on_original(words)
                steps = list(cleaned.steps)
            if turned == "on" and mode == "page":
                words = self._turned(body, words, language, psm)
        finally:
            self.slots.release()
        answer = {"contract": CONTRACT, "engine": self.engine.name, "engineVersion": version, "mode": mode,
                  "words": words}
        if size:
            answer["width"], answer["height"] = size
        if cleanup != "off":
            answer["cleanup"] = cleanup
            answer["cleanupSteps"] = steps
        return answer

    def _turned(self, body: bytes, words: list, language: str, psm: int) -> list:
        """The words with any turned column read again; the upright reading as it was when that fails (the extra read
        never stops a reading). Its type only is logged, nothing about the page."""
        try:
            import turned_text
            return turned_text.reread(body, words, lambda image: (
                self.engine.read_mode(image, language, psm, "page") if hasattr(self.engine, "read_mode")
                else self.engine.read(image, language, psm)))
        except Exception as e:  # noqa: BLE001 - a turned read that fails or runs out of time keeps the upright reading
            log.warning("turned text not read again type=%s", type(e).__name__)
            return words

    def _cleaned(self, body: bytes):
        """Task 0266: the page cleaned, or False when the clean-up fails (the page is then read as sent: the
        clean-up never stops a reading). Its type only is logged, nothing about the page."""
        try:
            if self.cleaner is None:
                import image_cleanup
                steps = self.cleanup_steps if self.cleanup_steps is not None else image_cleanup.STEPS
                self.cleaner = lambda image: image_cleanup.clean(image, steps)
            return self.cleaner(body)
        except Exception as e:  # noqa: BLE001 - read the page as sent
            log.warning("clean-up failed, page read as sent type=%s", type(e).__name__)
            return False


class ReadingServer(ThreadingHTTPServer):
    """Task 0235 (5) (B 5 Dec 23:11): Python's default listen backlog is 5. One app reading three sets opens more
    connections at once than that, and Windows refuses the rest (READING_FALLBACK CONNECT_FAILED with the service up).
    Connections now wait in a queue of 64; the reads themselves are still limited by --max-reads."""
    request_queue_size = 64
    daemon_threads = True

    def get_request(self):
        """Task 0245: on Windows, an answer larger than the client has read yet went whole into the system's send
        buffer; the client then stopped receiving some kilobytes before the end and was reset about 20 s later (the
        fallbacks' "fixed content-length: N, bytes received: M"; reproduced in test_reading_service.WholeAnswerTest).
        With no send buffer (SO_SNDBUF 0) Windows hands the answer over as the client reads it, and the answer arrives
        whole. Other systems keep their buffers."""
        conn, address = super().get_request()
        if os.name == "nt":
            try:
                conn.setsockopt(socket.SOL_SOCKET, socket.SO_SNDBUF, 0)
            except OSError:
                pass
        return conn, address

    def shutdown_request(self, request):
        """Task 0245 (design chat 6 Dec 03:38; B 03:16: answers ended before their Content-Length). On Windows a socket
        closed with bytes still unread in it is reset, and the reset can drop answer bytes the client has not read yet.
        So the service closes gently: it ends its side (the client sees the answer's end), reads and drops what the
        client still sends for at most LINGER_SECONDS, then closes."""
        try:
            request.shutdown(socket.SHUT_WR)
        except OSError:
            pass
        try:
            request.settimeout(LINGER_SECONDS)
            while request.recv(65536):
                pass
        except OSError:
            pass
        self.close_request(request)


# Task 0245: how long a closing connection waits for the client to close its side.
LINGER_SECONDS = 2.0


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
                if url.path not in ("/v1/read", "/v1/regions"):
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
                content_type = self.headers.get("Content-Type", "")
                if url.path == "/v1/regions":
                    self._send(200, service.page_regions(content_type, body))
                else:
                    self._send(200, service.read(parse_qs(url.query), content_type, body))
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
    parser.add_argument("--max-reads", type=int,
                        default=int(os.environ["READING_MAX_READS"]) if os.environ.get("READING_MAX_READS") else None,
                        help="pages read at once; more wait for a free slot up to --wait-seconds, then 503 BUSY "
                             "(default 4; engine doctr %d: it reads one page at a time and the others wait in line)"
                             % DOCTR_MAX_READS)
    parser.add_argument("--wait-seconds", type=float, default=float(os.environ.get("READING_WAIT_SECONDS", "30")),
                        help="how long a page waits for a free slot before 503 BUSY; keep it and a page's reading "
                             "under LexaVault's OCR timeout (60 s by default)")
    parser.add_argument("--engine", choices=("tesseract-passthrough", "doctr"),
                        default=os.environ.get("READING_ENGINE", "tesseract-passthrough"),
                        help="doctr: docTR for a page reading, Tesseract mode 11 for a sparse reading (task 0224)")
    parser.add_argument("--models", default=os.environ.get("READING_MODELS",
                                                           os.path.join(os.path.dirname(os.path.abspath(__file__)),
                                                                        "models")),
                        help="folder of the pinned docTR model files (engine doctr)")
    parser.add_argument("--device", choices=("cpu", "cuda"), default=os.environ.get("READING_DEVICE", "cpu"),
                        help="where docTR runs (engine doctr); cpu by default")
    parser.add_argument("--clean-up-steps", default=os.environ.get("READING_CLEAN_UP_STEPS", ""),
                        help="task 0266: the clean-up steps a request with cleanup=on gets, comma-separated from "
                             "perspective,deskew,contrast,watermark,despeckle (default all; needs numpy and OpenCV)")
    parser.add_argument("--regions", choices=("off", "docling"), default=os.environ.get("READING_REGIONS", "off"),
                        help="task 0295: docling answers POST /v1/regions with a one-page PDF's table cells "
                             "(needs requirements-docling.txt and --regions-models); off by default")
    parser.add_argument("--regions-models", default=os.environ.get("READING_REGIONS_MODELS",
                                                                   os.path.join(os.path.dirname(os.path.abspath(__file__)),
                                                                                "models-docling")),
                        help="folder of Docling's layout and TableFormer weights (--regions docling)")
    parser.add_argument("--regions-threads", type=int, default=int(os.environ.get("READING_REGIONS_THREADS", "4")),
                        help="CPU threads for Docling (--regions docling); 4 by default")
    parser.add_argument("--fetch-regions-models", action="store_true",
                        help="install step: download Docling's layout and TableFormer weights (no OCR models) into "
                             "--regions-models, then stop")
    parser.add_argument("--fetch-models", action="store_true",
                        help="install step: download the pinned docTR model files into --models, then stop")
    args = parser.parse_args(argv)
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    if args.fetch_models:
        return fetch_models(args.models)
    if args.fetch_regions_models:
        import page_regions
        return page_regions.fetch_regions_models(args.regions_models)
    tesseract = TesseractPassThrough(args.tesseract, args.timeout)
    engine = (DoctrWithTesseractSparse(args.models, args.device, tesseract, args.timeout) if args.engine == "doctr"
              else tesseract)
    max_reads = args.max_reads if args.max_reads is not None else (
        DOCTR_MAX_READS if args.engine == "doctr" else DEFAULT_MAX_READS)
    steps = [step.strip() for step in args.clean_up_steps.split(",") if step.strip()] or None
    if steps and not set(steps) <= {"perspective", "deskew", "contrast", "watermark", "despeckle"}:
        parser.error("--clean-up-steps: unknown step")
    regions = None
    if args.regions == "docling":
        import page_regions
        regions = page_regions.DoclingRegions(args.regions_models, max(1, args.regions_threads))
    service = Service(engine, max(1, max_reads), args.wait_seconds, cleanup_steps=steps, regions=regions)
    server = ReadingServer((args.host, args.port), handler_for(service))
    log.info("reading service on %s:%d, engine %s, regions %s, contract %s", args.host, args.port, service.engine.name,
             args.regions, CONTRACT)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    sys.exit(main())

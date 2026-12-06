"""Tests for the reading service (task 0218). Standard library only:  python -m unittest -v  (in this folder)."""
import json
import os
import shutil
import struct
import subprocess
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
import zlib
from http.server import ThreadingHTTPServer
from pathlib import Path

import reading_service as rs

SAMPLE = Path(__file__).resolve().parent.parent / "docs" / "training" / "assets" / "cases.png"


def tiny_png(width=3, height=2) -> bytes:
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)
    raw = b"".join(b"\x00" + b"\xff" * width for _ in range(height))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 0, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))


class FakeEngine:
    name = "fake"

    def __init__(self, fail=None, gate=None):
        self.fail = fail
        self.gate = gate
        self.calls = []

    def version(self):
        return "fake 1"

    def read(self, image, language, psm):
        self.calls.append((language, psm))
        if self.gate:
            self.gate.wait(5)
        if self.fail:
            raise self.fail
        return [{"block": 1, "paragraph": 1, "line": 1, "word": 1, "left": 1, "top": 1, "width": 1, "height": 1,
                 "confidence": 91.5, "text": "word"}]


class Running:
    def __init__(self, engine, max_reads=4, wait_seconds=30.0, labeller=None):
        self.service = rs.Service(engine, max_reads, wait_seconds, labeller)
        self.server = rs.ReadingServer(("127.0.0.1", 0), rs.handler_for(self.service))
        self.url = "http://127.0.0.1:%d" % self.server.server_address[1]
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def call(self, path, body=None, content_type="image/png"):
        request = urllib.request.Request(self.url + path, data=body, method="POST" if body is not None else "GET")
        if body is not None:
            request.add_header("Content-Type", content_type)
        try:
            with urllib.request.urlopen(request, timeout=10) as answer:
                return answer.status, json.loads(answer.read())
        except urllib.error.HTTPError as e:
            return e.code, json.loads(e.read())

    def close(self):
        self.server.shutdown()
        self.server.server_close()


class ContractTest(unittest.TestCase):
    def setUp(self):
        self.engine = FakeEngine()
        self.running = Running(self.engine)

    def tearDown(self):
        self.running.close()

    def test_health_names_engine_and_contract(self):
        status, body = self.running.call("/v1/health")
        self.assertEqual(200, status)
        self.assertEqual({"status": "ok", "contract": "1", "engine": "fake", "engineVersion": "fake 1"}, body)

    def test_read_answers_words_and_png_size(self):
        status, body = self.running.call("/v1/read?mode=page&language=eng&psm=6", tiny_png(3, 2))
        self.assertEqual(200, status)
        self.assertEqual(("1", "fake", "page", 3, 2), (body["contract"], body["engine"], body["mode"], body["width"],
                                                       body["height"]))
        self.assertEqual("word", body["words"][0]["text"])
        self.assertEqual([("eng", 6)], self.engine.calls)

    def test_sparse_mode_is_tesseract_sparse_text_whatever_psm_says(self):
        self.running.call("/v1/read?mode=sparse&psm=6", tiny_png())
        self.assertEqual([("eng", 11)], self.engine.calls)

    def test_not_an_image_is_400_with_a_code_only(self):
        status, body = self.running.call("/v1/read", b"%PDF-1.7 not a page image")
        self.assertEqual((400, {"contract": "1", "error": "UNREADABLE_IMAGE"}), (status, body))
        self.assertEqual([], self.engine.calls)

    def test_wrong_content_type_is_400(self):
        status, _ = self.running.call("/v1/read", tiny_png(), content_type="application/octet-stream")
        self.assertEqual(400, status)

    def test_bad_mode_language_or_psm_is_400(self):
        for query in ("mode=both", "language=eng;rm", "psm=x", "psm=14"):
            status, body = self.running.call("/v1/read?" + query, tiny_png())
            self.assertEqual((400, "BAD_REQUEST"), (status, body["error"]), query)

    def test_too_large_is_413(self):
        old = rs.MAX_IMAGE_BYTES
        rs.MAX_IMAGE_BYTES = 10
        try:
            status, body = self.running.call("/v1/read", tiny_png())
        finally:
            rs.MAX_IMAGE_BYTES = old
        self.assertEqual((413, "IMAGE_TOO_LARGE"), (status, body["error"]))

    def test_unknown_path_is_404(self):
        self.assertEqual(404, self.running.call("/v1/other")[0])

    def test_engine_failure_answers_its_code_and_no_text(self):
        for error, code in ((rs.ReadingError(500, "ENGINE_FAILED"), 500), (rs.ReadingError(504, "ENGINE_TIMEOUT"), 504),
                            (RuntimeError("SSN 123-45-6789"), 500)):
            self.engine.fail = error
            with self.assertLogs("reading-service") as logged:
                status, body = self.running.call("/v1/read", tiny_png())
            self.assertNotIn("123", " ".join(logged.output))
            self.assertEqual(code, status)
            self.assertEqual({"contract", "error"}, set(body))
            self.assertNotIn("123", json.dumps(body))


class FakeLabeller:
    """Task 0259: answers O for every word, after the real word check (labeller_model.check_words)."""
    version = "fake-labeller"

    def label(self, words):
        import labeller_model
        return [("O", 0.9) for _ in labeller_model.check_words(words)]


def label_body(words):
    return json.dumps({"words": words}).encode("utf-8")


WORD = {"text": "SSN:", "left": 0.1, "top": 0.2, "width": 0.05, "height": 0.01, "confidence": 0.97}


class LabelTest(unittest.TestCase):
    """Task 0259: POST /v1/label, shadow mode."""

    def test_off_is_404_labeller_off_and_health_is_unchanged(self):
        running = Running(FakeEngine())
        try:
            status, body = running.call("/v1/label", label_body([WORD]), "application/json")
            self.assertEqual((404, {"contract": "1", "error": "LABELLER_OFF"}), (status, body))
            self.assertNotIn("labeller", running.call("/v1/health")[1])
        finally:
            running.close()

    def test_on_answers_a_tag_and_probability_per_word_and_health_names_it(self):
        running = Running(FakeEngine(), labeller=FakeLabeller())
        try:
            status, body = running.call("/v1/label", label_body([WORD, dict(WORD, text="123-45-6789")]),
                                        "application/json")
            self.assertEqual(200, status)
            self.assertEqual({"contract": "1", "labeller": "fake-labeller",
                              "labels": [{"tag": "O", "p": 0.9}, {"tag": "O", "p": 0.9}]}, body)
            self.assertEqual("fake-labeller", running.call("/v1/health")[1]["labeller"])
        finally:
            running.close()

    def test_a_bad_request_is_400_and_nothing_is_guessed(self):
        running = Running(FakeEngine(), labeller=FakeLabeller())
        try:
            for body, kind in ((b"not json", "application/json"), (label_body([WORD]), "text/plain"),
                               (label_body([dict(WORD, left=1.5)]), "application/json"),
                               (label_body([dict(WORD, text=None)]), "application/json"),
                               (json.dumps({"words": "x"}).encode(), "application/json"),
                               (json.dumps([WORD]).encode(), "application/json")):
                status, answer = running.call("/v1/label", body, kind)
                self.assertEqual((400, {"contract": "1", "error": "BAD_REQUEST"}), (status, answer), body[:30])
        finally:
            running.close()

    def test_too_many_bytes_is_413(self):
        running = Running(FakeEngine(), labeller=FakeLabeller())
        try:
            status, body = running.call("/v1/label", b"x" * (rs.MAX_LABEL_BYTES + 1), "application/json")
            self.assertEqual((413, {"contract": "1", "error": "TOO_LARGE"}), (status, body))
        finally:
            running.close()


class BusyTest(unittest.TestCase):
    """Over the limit a read waits for a free slot (design chat 5 Dec 07:46); BUSY only when the wait runs out."""

    def _first_read_holds_the_only_slot(self, running):
        first = threading.Thread(target=running.call, args=("/v1/read", tiny_png()))
        first.start()
        for _ in range(100):
            if running.service.engine.calls:
                break
            threading.Event().wait(0.02)
        return first

    def test_a_read_over_the_limit_waits_and_is_read(self):
        gate = threading.Event()
        running = Running(FakeEngine(gate=gate), max_reads=1, wait_seconds=10)
        try:
            first = self._first_read_holds_the_only_slot(running)
            threading.Timer(0.3, gate.set).start()
            status, body = running.call("/v1/read", tiny_png())
            self.assertEqual(200, status)
            self.assertEqual("word", body["words"][0]["text"])
            self.assertEqual(2, len(running.service.engine.calls), "both pages read by the engine, none refused")
        finally:
            gate.set()
            first.join(5)
            running.close()

    def test_a_read_whose_wait_runs_out_is_503_busy(self):
        gate = threading.Event()
        running = Running(FakeEngine(gate=gate), max_reads=1, wait_seconds=0.2)
        try:
            first = self._first_read_holds_the_only_slot(running)
            status, body = running.call("/v1/read", tiny_png())
            self.assertEqual((503, "BUSY"), (status, body["error"]))
            self.assertEqual(1, len(running.service.engine.calls), "the waiting page was never read")
        finally:
            gate.set()
            first.join(5)
            running.close()


class ConnectsTest(unittest.TestCase):
    """Task 0235 (5): 32 connections opened at once all wait to be served; none is refused."""

    def test_32_connects_at_once_are_all_answered(self):
        import socket
        server = rs.ReadingServer(("127.0.0.1", 0), rs.handler_for(rs.Service(FakeEngine(), 4, 30.0)))
        port = server.server_address[1]
        sockets, refused = [], 0
        try:
            # The server accepts nothing yet: every connection must wait in the listen queue.
            for _ in range(32):
                s = socket.socket()
                s.settimeout(3)
                try:
                    s.connect(("127.0.0.1", port))
                    sockets.append(s)
                except OSError:
                    refused += 1
                    s.close()
            self.assertEqual(0, refused, "connections refused")
            threading.Thread(target=server.serve_forever, daemon=True).start()
            answered = 0
            for s in sockets:
                s.sendall(b"GET /v1/health HTTP/1.1\r\nHost: x\r\nConnection: close\r\n\r\n")
                if b" 200 " in s.recv(64).split(b"\r\n", 1)[0]:
                    answered += 1
            self.assertEqual(32, answered)
        finally:
            for s in sockets:
                s.close()
            server.shutdown()
            server.server_close()

    def test_the_queue_is_64(self):
        self.assertGreaterEqual(rs.ReadingServer.request_queue_size, 64)


class WholeAnswerTest(unittest.TestCase):
    """Task 0245 (design chat 6 Dec 03:38; B 03:16): answers ended before their Content-Length ("fixed content-length: N,
    bytes received: M"). On Windows a socket closed with bytes still unread in it is reset, and the reset can drop
    answer bytes the client has not read yet. The service now closes gently: it ends its side, reads what is left for
    a short while, then closes."""

    class ManyWords(FakeEngine):
        def read(self, image, language, psm):
            return [{"block": 1, "paragraph": 1, "line": i // 10 + 1, "word": i % 10 + 1, "left": i, "top": 1,
                     "width": 5, "height": 5, "confidence": 90.0, "text": "w%05d" % i} for i in range(40000)]

    def test_the_whole_answer_arrives_when_the_client_sent_more_than_its_length(self):
        import socket
        import time
        running = Running(self.ManyWords())
        try:
            port = running.server.server_address[1]
            body = tiny_png(10, 10)
            head = ("POST /v1/read?mode=page HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Type: image/png\r\n"
                    "Content-Length: %d\r\n\r\n" % len(body)).encode("ascii")
            with socket.create_connection(("127.0.0.1", port), timeout=20) as s:
                s.sendall(head + body + b"\r\n" * 64)  # bytes past the length the server never reads
                time.sleep(1.0)  # the client reads late, as a busy app does
                data = b""
                try:
                    while True:
                        part = s.recv(65536)
                        if not part:
                            break
                        data += part
                except ConnectionResetError:
                    pass
            header, _, answer = data.partition(b"\r\n\r\n")
            length = int([line for line in header.decode("ascii").split("\r\n")
                          if line.lower().startswith("content-length:")][0].split(":")[1])
            self.assertEqual(length, len(answer), "the whole answer")
        finally:
            running.close()


class TsvTest(unittest.TestCase):
    def test_only_word_rows_with_text(self):
        tsv = "\n".join([
            "level\tpage_num\tblock_num\tpar_num\tline_num\tword_num\tleft\ttop\twidth\theight\tconf\ttext",
            "1\t1\t0\t0\t0\t0\t0\t0\t100\t50\t-1\t",
            "5\t1\t1\t1\t1\t1\t10\t20\t30\t12\t96.123456\tSSN",
            "5\t1\t1\t1\t1\t2\t45\t20\t5\t12\t-1\t ",
            "5\t1\t2\t1\t1\t1\t5\t40\t9\t11\t0\tx"])
        words = rs.words_from_tsv(tsv)
        self.assertEqual(["SSN", "x"], [w["text"] for w in words])
        self.assertEqual(96.123456, words[0]["confidence"])
        self.assertEqual((2, 5, 40, 9, 11), tuple(words[1][k] for k in ("block", "left", "top", "width", "height")))


@unittest.skipUnless(shutil.which("tesseract") and SAMPLE.is_file(), "Tesseract or the sample page is not here")
class PassThroughTest(unittest.TestCase):
    """The pass-through reads a page from its standard input exactly as Tesseract reads the same page from a file."""

    def test_same_words_as_tesseract_reading_the_file(self):
        engine = rs.TesseractPassThrough("tesseract", 120)
        through = engine.read(SAMPLE.read_bytes(), "eng", 3)
        with tempfile.TemporaryDirectory() as folder:
            base = os.path.join(folder, "out")
            subprocess.run(["tesseract", str(SAMPLE), base, "-l", "eng", "--psm", "3", "tsv"], check=True,
                           capture_output=True, timeout=120)
            direct = rs.words_from_tsv(Path(base + ".tsv").read_text(encoding="utf-8"))
        self.assertGreater(len(direct), 10)
        self.assertEqual(direct, through)


if __name__ == "__main__":
    unittest.main()

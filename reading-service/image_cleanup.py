"""Task 0266: an optional clean-up of a page image before it is read (owner 6 Dec 19:14, internal switch, off by default).

Five steps, each one only when the page needs it:

- perspective: a phone photo of a page (the page a four-cornered shape on a plainer background) is flattened;
- deskew: a page turned by 0.3 to 8 degrees is straightened (the canvas grows, so nothing is cut off);
- contrast: a faded page (its darkest and lightest ink close together) is stretched to black and white;
- watermark: light ink (a pale, often diagonal 'TEST - NOT FOR PRODUCTION USE') is faded to white, after contrast;
- despeckle: a page full of specks (a fax) loses its one- and two-pixel dots; strokes are kept.

The words are read from the cleaned image, and every word's box is mapped back to the image that was sent: redaction
boxes are drawn on the original page, never on the cleaned one. The two moving steps (perspective, deskew) are one
3x3 matrix from the original to the cleaned image; a box goes back through its inverse, corner by corner, and is the
smallest upright box around the four corners, rounded outwards and kept inside the page.

Needs numpy and OpenCV (opencv-python, Apache-2.0; already installed with python-doctr, pinned in
requirements-doctr.txt). Imported only when a request asks for the clean-up. Nothing about a page is logged or kept.
"""
from __future__ import annotations

import math

import cv2
import numpy as np

STEPS = ("perspective", "deskew", "contrast", "watermark", "despeckle")

# deskew: the angles looked at, and the smallest turn worth correcting
MAX_SKEW_DEGREES = 8.0
MIN_SKEW_DEGREES = 0.3
# perspective: the page shape must cover this share of the photo, and the photo outside it must be plain
MIN_PAGE_SHARE = 0.30
MAX_PAGE_SHARE = 0.95
MAX_EDGES_OUTSIDE = 0.01
# contrast: stretched when the darkest and lightest ink are closer than this (0 to 255)
MIN_INK_RANGE = 160
# watermark: after contrast, ink lighter than this is faded to white
WATERMARK_LIGHTEST_KEPT = 200
# despeckle: dark specks of at most this many pixels, removed when they are this share of all dark shapes or more
SPECK_PIXELS = 2
MIN_SPECK_SHARE = 0.5


class Cleaned:
    """The cleaned image (PNG bytes), the steps that changed it, and the matrix from the original to the cleaned."""

    def __init__(self, png: bytes, steps: list[str], to_cleaned: np.ndarray, width: int, height: int):
        self.png = png
        self.steps = steps
        self.to_cleaned = to_cleaned
        self.to_original = np.linalg.inv(to_cleaned)
        self.width = width
        self.height = height

    def box_on_original(self, left: int, top: int, width: int, height: int) -> tuple[int, int, int, int]:
        """A box on the cleaned image as the smallest upright box on the original around its four corners."""
        corners = np.array([[left, top], [left + width, top], [left, top + height], [left + width, top + height]],
                           dtype=np.float64).reshape(-1, 1, 2)
        back = cv2.perspectiveTransform(corners, self.to_original).reshape(-1, 2)
        x0 = min(max(0, math.floor(back[:, 0].min())), self.width)
        y0 = min(max(0, math.floor(back[:, 1].min())), self.height)
        x1 = min(max(x0, math.ceil(back[:, 0].max())), self.width)
        y1 = min(max(y0, math.ceil(back[:, 1].max())), self.height)
        return x0, y0, x1 - x0, y1 - y0

    def words_on_original(self, words: list[dict]) -> list[dict]:
        out = []
        for word in words:
            left, top, width, height = self.box_on_original(word["left"], word["top"], word["width"], word["height"])
            out.append({**word, "left": left, "top": top, "width": width, "height": height})
        return out


def decode(image: bytes) -> np.ndarray:
    gray = cv2.imdecode(np.frombuffer(image, dtype=np.uint8), cv2.IMREAD_GRAYSCALE)
    if gray is None:
        raise ValueError("not an image")
    return gray


def clean(image: bytes, steps=STEPS) -> Cleaned:
    """The page cleaned by the steps asked for (in STEPS order), each only where the page needs it."""
    gray = decode(image)
    height, width = gray.shape[:2]
    to_cleaned = np.eye(3)
    done = []
    if "perspective" in steps:
        flat = flatten_photo(gray)
        if flat is not None:
            gray, matrix = flat
            to_cleaned = matrix @ to_cleaned
            done.append("perspective")
    if "deskew" in steps:
        angle = skew_degrees(gray)
        if abs(angle) >= MIN_SKEW_DEGREES:
            gray, matrix = rotate(gray, angle)
            to_cleaned = matrix @ to_cleaned
            done.append("deskew")
    if "contrast" in steps:
        stretched = stretch_contrast(gray)
        if stretched is not None:
            gray = stretched
            done.append("contrast")
    if "watermark" in steps:
        faded = fade_light_ink(gray)
        if faded is not None:
            gray = faded
            done.append("watermark")
    if "despeckle" in steps:
        clear = remove_specks(gray)
        if clear is not None:
            gray = clear
            done.append("despeckle")
    ok, png = cv2.imencode(".png", cv2.cvtColor(gray, cv2.COLOR_GRAY2BGR))
    if not ok:
        raise ValueError("not encoded")
    return Cleaned(png.tobytes(), done, to_cleaned, width, height)


# ----------------------------------------------------------------------------------------------------- the steps

def ink(gray: np.ndarray) -> np.ndarray:
    """Dark ink as 255, paper as 0 (Otsu's threshold)."""
    _, binary = cv2.threshold(gray, 0, 255, cv2.THRESH_BINARY_INV + cv2.THRESH_OTSU)
    return binary


def skew_degrees(gray: np.ndarray) -> float:
    """The turn in degrees (OpenCV's sense, as rotate() takes it) that straightens the page: the angle at which the
    rows of ink are sharpest (projection profile), on a copy at most 1000 pixels wide; 0 for a page with too little
    ink."""
    scale = min(1.0, 1000.0 / max(gray.shape))
    small = cv2.resize(gray, None, fx=scale, fy=scale, interpolation=cv2.INTER_AREA) if scale < 1 else gray
    binary = ink(small)
    if cv2.countNonZero(binary) < 0.002 * binary.size:
        return 0.0
    h, w = binary.shape
    centre = (w / 2.0, h / 2.0)

    def sharpness(angle: float) -> float:
        turned = cv2.warpAffine(binary, cv2.getRotationMatrix2D(centre, angle, 1.0), (w, h),
                                flags=cv2.INTER_NEAREST, borderValue=0)
        rows = turned.sum(axis=1, dtype=np.float64)
        return float(np.square(np.diff(rows)).sum())

    coarse = np.arange(-MAX_SKEW_DEGREES, MAX_SKEW_DEGREES + 1e-9, 0.25)
    best = max(coarse, key=sharpness)
    fine = np.arange(best - 0.25, best + 0.25 + 1e-9, 0.05)
    best = max(fine, key=sharpness)
    return float(round(best, 2))


def rotate(gray: np.ndarray, angle: float) -> tuple[np.ndarray, np.ndarray]:
    """The page turned by angle degrees about its centre on a canvas large enough to keep all of it (white around)."""
    h, w = gray.shape[:2]
    matrix = cv2.getRotationMatrix2D((w / 2.0, h / 2.0), angle, 1.0)
    cos, sin = abs(matrix[0, 0]), abs(matrix[0, 1])
    new_w, new_h = int(math.ceil(h * sin + w * cos)), int(math.ceil(h * cos + w * sin))
    matrix[0, 2] += new_w / 2.0 - w / 2.0
    matrix[1, 2] += new_h / 2.0 - h / 2.0
    turned = cv2.warpAffine(gray, matrix, (new_w, new_h), flags=cv2.INTER_CUBIC, borderValue=255)
    return turned, np.vstack([matrix, [0.0, 0.0, 1.0]])


def order_corners(points: np.ndarray) -> np.ndarray:
    """Four corners as top-left, top-right, bottom-right, bottom-left."""
    points = points.reshape(4, 2).astype(np.float64)
    total = points.sum(axis=1)
    diff = np.diff(points, axis=1).reshape(-1)
    return np.array([points[np.argmin(total)], points[np.argmin(diff)], points[np.argmax(total)],
                     points[np.argmax(diff)]])


def flatten_photo(gray: np.ndarray):
    """A photographed page flattened, with the matrix from the photo to the flat page; None when the photo shows no
    page shape, the shape covers too little or nearly all of it, or the photo outside the shape is not plain (ink
    there would be cut off, so the page is then left as it is)."""
    h, w = gray.shape[:2]
    scale = min(1.0, 1000.0 / max(h, w))
    small = cv2.resize(gray, None, fx=scale, fy=scale, interpolation=cv2.INTER_AREA) if scale < 1 else gray
    edges = cv2.Canny(cv2.GaussianBlur(small, (5, 5), 0), 50, 150)
    closed = cv2.dilate(edges, np.ones((3, 3), np.uint8), iterations=2)
    contours, _ = cv2.findContours(closed, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    if not contours:
        return None
    biggest = max(contours, key=cv2.contourArea)
    quad = cv2.approxPolyDP(biggest, 0.02 * cv2.arcLength(biggest, True), True)
    if len(quad) != 4 or not cv2.isContourConvex(quad):
        return None
    share = cv2.contourArea(quad) / float(small.shape[0] * small.shape[1])
    if not MIN_PAGE_SHARE <= share <= MAX_PAGE_SHARE:
        return None
    outside = np.full(small.shape, 255, np.uint8)
    cv2.fillConvexPoly(outside, quad.reshape(-1, 2), 0)
    # The page's own edge is not 'outside'.
    outside = cv2.erode(outside, np.ones((15, 15), np.uint8))
    area = cv2.countNonZero(outside)
    if area == 0 or cv2.countNonZero(cv2.bitwise_and(edges, outside)) > MAX_EDGES_OUTSIDE * area:
        return None
    corners = order_corners(quad) / scale
    top = np.linalg.norm(corners[1] - corners[0])
    bottom = np.linalg.norm(corners[2] - corners[3])
    left = np.linalg.norm(corners[3] - corners[0])
    right = np.linalg.norm(corners[2] - corners[1])
    out_w, out_h = int(round(max(top, bottom))), int(round(max(left, right)))
    if out_w < 50 or out_h < 50:
        return None
    target = np.array([[0, 0], [out_w - 1, 0], [out_w - 1, out_h - 1], [0, out_h - 1]], dtype=np.float64)
    matrix = cv2.getPerspectiveTransform(corners.astype(np.float32), target.astype(np.float32)).astype(np.float64)
    flat = cv2.warpPerspective(gray, matrix, (out_w, out_h), flags=cv2.INTER_CUBIC, borderValue=255)
    return flat, matrix


def stretch_contrast(gray: np.ndarray):
    """A faded page stretched so its darkest ink is black and its paper white; None when its range is already wide."""
    dark, light = np.percentile(gray, (0.5, 99.5))
    if light - dark >= MIN_INK_RANGE or light - dark < 10:
        return None
    stretched = (gray.astype(np.float32) - dark) * (255.0 / (light - dark))
    return np.clip(stretched, 0, 255).astype(np.uint8)


def fade_light_ink(gray: np.ndarray):
    """Light ink (lighter than WATERMARK_LIGHTEST_KEPT) away from dark ink, a pale watermark, made white; None when
    the page has none. Light pixels beside dark ink (the soft edge of every letter) are kept."""
    dark = cv2.dilate((gray <= WATERMARK_LIGHTEST_KEPT).astype(np.uint8) & (gray < 128).astype(np.uint8),
                      np.ones((5, 5), np.uint8))
    light = (gray > WATERMARK_LIGHTEST_KEPT) & (gray < 250) & (dark == 0)
    if np.count_nonzero(light) < 0.001 * gray.size:
        return None
    faded = gray.copy()
    faded[light] = 255
    return faded


def remove_specks(gray: np.ndarray):
    """Dark specks of at most SPECK_PIXELS pixels made white, when specks are most of the page's dark shapes (a
    fax); None otherwise. Strokes, dots of i and full stops (larger than a speck) stay."""
    binary = ink(gray)
    count, labels, stats, _ = cv2.connectedComponentsWithStats(binary, connectivity=8)
    if count <= 1:
        return None
    sizes = stats[1:, cv2.CC_STAT_AREA]
    specks = np.flatnonzero(sizes <= SPECK_PIXELS) + 1
    if len(specks) < MIN_SPECK_SHARE * len(sizes):
        return None
    clear = gray.copy()
    clear[np.isin(labels, specks)] = 255
    return clear

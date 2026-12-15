// review-folder.mjs's picture: the original and the delivered page side by side, the key's values outlined on the
// original only. Made-up pictures, drawn here; no test page and no value.
import { execFileSync } from 'node:child_process';
import { mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';
import assert from 'node:assert/strict';

const here = dirname(fileURLToPath(import.meta.url));

// A small helper program: draws a white page, writes it, and reads back pixels of a review picture.
const HELPER = `
import java.awt.image.BufferedImage; import java.io.File; import javax.imageio.ImageIO;
public class Pages {
  public static void main(String[] a) throws Exception {
    if (a[0].equals("page")) { BufferedImage p = new BufferedImage(200, 260, BufferedImage.TYPE_INT_RGB);
      for (int y = 0; y < 260; y++) for (int x = 0; x < 200; x++) p.setRGB(x, y, 0xFFFFFF); ImageIO.write(p, "png", new File(a[1])); return; }
    BufferedImage r = ImageIO.read(new File(a[1])); StringBuilder s = new StringBuilder(r.getWidth() + " " + r.getHeight());
    for (int i = 2; i < a.length; i += 2) s.append(" ").append(Integer.toHexString(r.getRGB(Integer.parseInt(a[i]), Integer.parseInt(a[i + 1])) & 0xFFFFFF));
    System.out.println(s);
  }
}`;

test('the review picture is 1400 wide, outlines a value on the original side, and leaves the delivered side as it is', () => {
  const dir = mkdtempSync(join(tmpdir(), 'review-'));
  const helper = join(dir, 'Pages.java');
  writeFileSync(helper, HELPER);
  const page = join(dir, 'page.png'), out = join(dir, 'review.png');
  execFileSync('java', [helper, 'page', page]);
  // a value at 25%..75% across, 50% down: its outline's left edge sits at x = 0.25 * 692 - 2 on the left half
  execFileSync('java', [join(here, 'ReviewPage.java'), out, page, page, '1,v,0.25,0.5,0.5,0.05']);
  const half = (1400 - 16) / 2, head = 28, height = Math.round(260 * (half / 200));
  const xLeft = Math.round(0.25 * half) - 2, yMid = head + Math.round(0.5 * height) + 10;
  const [w, h, onOriginal, onDelivered] = execFileSync('java', [helper, 'read', out, String(xLeft), String(yMid), String(half + 16 + xLeft), String(yMid)], { encoding: 'utf8' }).trim().split(' ');
  assert.equal(Number(w), 1400);
  assert.equal(Number(h), height + head);
  assert.equal(onOriginal, 'dc0000');
  assert.equal(onDelivered, 'ffffff');
});

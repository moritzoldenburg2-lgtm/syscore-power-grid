#!/usr/bin/env python3
"""M2-core-ci-parity IoU verification (one-shot).

Checks:
  - every textures/item/*_bucket.png vs core sulfuric_acid_bucket.png (IoU >= 0.85, target 1.0)
  - electrical_steel_{ingot,foil,plate,dust} + nbti_superconductor_ingot vs tools/templates/ingot.png
"""
import glob
import os
import sys

import numpy as np
from PIL import Image

ROOT = "/home/madmin/projects/syscore-power-grid"
CORE_ITEM_DIR = ("/home/madmin/projects/syscore-core/build/resources/main/"
                 "assets/syscore/textures/item/sulfuric_acid_bucket.png")
INGOT_TPL = "/home/madmin/projects/syscore-core/tools/templates/ingot.png"


def mask_of(path):
    a = np.array(Image.open(path).convert("RGBA"))
    return a[:, :, 3] > 16


def iou(a, b):
    A, B = mask_of(a), mask_of(b)
    if A.shape != B.shape:
        return -1.0
    inter = int((A & B).sum())
    union = int((A | B).sum())
    return inter / union if union else 1.0


def main():
    fails = []
    print("== Bucket IoU vs core sulfuric_acid_bucket.png ==")
    for p in sorted(glob.glob(os.path.join(
            ROOT, "src/main/resources/assets/syscore_power/textures/item/*_bucket.png"))):
        v = iou(p, CORE_ITEM_DIR)
        status = "OK" if v >= 0.85 else "FAIL"
        print(f"  {os.path.basename(p):42s} IoU={v:.3f} [{status}]")
        if v < 0.85:
            fails.append((p, v))

    print("== Ingot-family IoU vs core tools/templates/ingot.png ==")
    for name in ("electrical_steel_ingot", "electrical_steel_foil",
                 "electrical_steel_plate", "electrical_steel_dust",
                 "nbti_superconductor_ingot"):
        p = os.path.join(ROOT, f"src/main/resources/assets/syscore_power/textures/item/{name}.png")
        if not os.path.exists(p):
            print(f"  {name:42s} MISSING [FAIL]")
            fails.append((p, -1.0))
            continue
        v = iou(p, INGOT_TPL)
        status = "OK" if v >= 0.85 else "FAIL"
        print(f"  {name:42s} IoU={v:.3f} [{status}]")
        if v < 0.85:
            fails.append((p, v))

    if fails:
        print("RESULT: FAIL", fails)
        sys.exit(1)
    print("RESULT: ALL OK (IoU >= 0.85)")


if __name__ == "__main__":
    main()
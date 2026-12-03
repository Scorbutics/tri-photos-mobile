#!/usr/bin/env python3
"""
Generates the parity fixtures of shared/src/jvmTest/resources/fixtures/ by running the
original Python sorter (tri_photos.py, tri_commun.py, tri_ia.py) on SYNTHETIC data:
no real photo, place or person is involved.

Usage (with the Python sorter's virtualenv, which has numpy and scipy):
    python tools/make_fixtures.py /path/to/tri-photos
"""
from __future__ import annotations

import datetime as dt
import json
import random
import sys
import tempfile
from pathlib import Path

import numpy as np

OUT = Path(__file__).resolve().parent.parent / "shared/src/jvmTest/resources/fixtures"
EPOCH = dt.datetime(1970, 1, 1)

# Synthetic geography: a home city and destinations at various distances.
HOME = (48.8566, 2.3522)  # Paris
PLACES = {
    "near": (48.8049, 2.1204),    # ~18 km: still home
    "lyon": (45.7640, 4.8357),    # ~390 km
    "rome": (41.9028, 12.4964),
    "tokyo": (35.6762, 139.6503),
}


def wall(d: dt.datetime) -> int:
    return int((d - EPOCH).total_seconds())


def timeline(rng: random.Random, start: dt.datetime, days: int) -> list[dict]:
    """Days at home with a few photos, broken by trips with gaps inside them."""
    items, day = [], 0
    while day < days:
        if rng.random() < 0.06:
            place = rng.choice(list(PLACES))
            length = rng.randint(2, 12)
            for k in range(length):
                if rng.random() < 0.15:  # a day without photos, sometimes a long gap
                    continue
                for _ in range(rng.randint(0, 9)):
                    items.append(photo(rng, start + dt.timedelta(days=day + k), PLACES[place]))
            day += length + (rng.randint(3, 6) if rng.random() < 0.2 else 0)
        else:
            for _ in range(rng.choice([0, 0, 0, 1, 2, 4])):
                items.append(photo(rng, start + dt.timedelta(days=day), HOME))
            day += 1
    items.sort(key=lambda x: x["wall"])
    return items


def photo(rng: random.Random, day: dt.datetime, where: tuple[float, float]) -> dict:
    t = day + dt.timedelta(seconds=rng.randint(7 * 3600, 23 * 3600))
    kind = rng.random()
    item = {"wall": wall(t), "lat": None, "lon": None, "make": True, "theme": None, "category": None}
    if kind < 0.05:  # received picture: no camera, no place
        item["make"] = False
    elif rng.random() < 0.7:
        item["lat"] = where[0] + rng.uniform(-0.05, 0.05)
        item["lon"] = where[1] + rng.uniform(-0.05, 0.05)
    r = rng.random()
    if r < 0.03:
        item["theme"] = "Recettes"
    elif r < 0.06:
        item["category"] = "Reçus"
    return item


def run_plan(tp, src: Path, photos_in: list[dict], cfg: dict) -> dict[str, str]:
    """Runs tri_photos.build_plan; returns {relative path: destination}."""
    out = src / ".tri_photos"
    out.mkdir(exist_ok=True)
    args = tp.analyse_defaults(str(src), home_lat=cfg["home"][0], home_lon=cfg["home"][1],
                               trip_km=cfg["tripKm"], trip_gap_days=cfg["tripGapDays"],
                               trip_min_photos=cfg["tripMinItems"])
    photos = []
    for it in photos_in:
        p = tp.Photo(path=str(src / it["rel"]),
                     date=(EPOCH + dt.timedelta(seconds=it["wall"])).isoformat(),
                     lat=it["lat"], lon=it["lon"], make="Maker" if it["make"] else None)
        if not tp.sorted_folder(Path(it["rel"])):
            p.theme = it["theme"] or ""
            p.category = it["category"] or ""
        photos.append(p)
    tp.build_plan(args, photos, photos, None, out)
    return {str(Path(p.path).relative_to(src)): p.destination for p in photos}


def planner_cases(tp, tri_commun) -> list[dict]:
    # Stand-in for reverse geocoding, reproduced by the Kotlin tests.
    tp.trip_label = lambda coords: tri_commun.safe_name(f"{len(coords)} lieux")
    cases = []
    for seed, cfg in [(1, dict(tripKm=100.0, tripGapDays=3.0, tripMinItems=8)),
                      (2, dict(tripKm=100.0, tripGapDays=3.0, tripMinItems=8)),
                      (3, dict(tripKm=50.0, tripGapDays=1.5, tripMinItems=3))]:
        cfg["home"] = list(HOME)
        rng = random.Random(seed)
        items = timeline(rng, dt.datetime(2023, 1, 1), 540)
        for n, it in enumerate(items):
            it["name"] = f"IMG_{n:05d}.jpg"
        with tempfile.TemporaryDirectory() as tmp:
            src = Path(tmp)
            # Split the timeline in the middle of the largest trip found near the middle,
            # so that new photos continue a trip that is already sorted.
            whole = run_plan(tp, src, [{**it, "rel": it["name"]} for it in items], cfg)
            by_trip: dict[str, list[int]] = {}
            for n, it in enumerate(items):
                if whole[it["name"]].startswith("Voyages/"):
                    by_trip.setdefault(whole[it["name"]], []).append(n)
            middle = [t for t in by_trip.values() if len(items) // 3 < t[0] < 2 * len(items) // 3]
            biggest = max(middle, key=len)
            half = biggest[len(biggest) // 2]
            # First run: the first part is new, as dropped at the root.
            first = [{**it, "rel": it["name"]} for it in items[:half]]
            dest = run_plan(tp, src, first, cfg)
            # The user renames, by hand, the trip that the next photos continue.
            cut_trip = dest[items[half - 1]["name"]]
            renamed = {cut_trip: "Voyages/Renamed by hand"} if cut_trip.startswith("Voyages/") else {}
            # Second run: sorted photos stay, the second half arrives in Import/.
            second = [{**it, "rel": f"{renamed.get(dest[it['name']], dest[it['name']])}/{it['name']}"}
                      for it in items[:half]]
            second += [{**it, "rel": f"Import/{it['name']}"} for it in items[half:]]
            expected = run_plan(tp, src, second, cfg)
        cases.append({"seed": seed, "config": cfg,
                      "items": [{k: v for k, v in it.items() if k != "name"} for it in second],
                      "expected": [expected[it["rel"]] for it in second]})
    return cases


def clustering_cases(tri_ia) -> dict:
    from scipy.cluster.hierarchy import fcluster, linkage
    rng = np.random.default_rng(7)
    dim, cases = 32, []
    for n_groups, n in [(6, 150), (12, 300)]:
        centres = rng.normal(size=(n_groups, dim))
        idx = rng.integers(0, n_groups, size=n)
        spread = rng.uniform(0.2, 0.9, size=n_groups)[idx][:, None]
        E = centres[idx] + spread * rng.normal(size=(n, dim))
        outliers = rng.random(n) < 0.1
        E[outliers] = 3 * rng.normal(size=(int(outliers.sum()), dim))
        E = (E / np.linalg.norm(E, axis=1, keepdims=True)).astype(np.float32)
        Z = linkage(E.astype(np.float64), method="average", metric="cosine")
        cuts = {str(t): fcluster(Z, t=t, criterion="distance").tolist()
                for t in (0.15, 0.25, 0.35, 0.6)}
        # Group profiles, with the same formula as decouvrir in tri_photos.py.
        labels = cuts["0.25"]
        profiles = []
        for lab in sorted(set(labels)):
            members = [i for i, l in enumerate(labels) if l == lab]
            if len(members) < 3:
                continue
            M = E[members]
            c = M.mean(0)
            c /= np.linalg.norm(c)
            sims = M @ c
            seuil = float(max(0.5, np.percentile(sims, 10) - 0.02))
            profiles.append({"members": members, "centre": c.tolist(), "seuil": seuil})
        cases.append({"vectors": E.tolist(), "cuts": cuts, "profiles": profiles})

    # Matching new images against named groups (tri_ia.Groups).
    groups = [{"nom": "Reçus & tickets", "action": "revoir"},
              {"nom": "Plantes", "action": "theme"},
              {"nom": "Chats", "action": "garder"},
              {"nom": "Écrans / captures", "action": "revoir"}]
    centres = rng.normal(size=(len(groups), dim))
    centres /= np.linalg.norm(centres, axis=1, keepdims=True)
    for g, c in zip(groups, centres):
        g["centre"] = c.tolist()
        g["seuil"] = float(rng.uniform(0.55, 0.8))
    queries = centres[rng.integers(0, len(groups), 80)] + rng.uniform(0.1, 1.2, (80, 1)) * rng.normal(size=(80, dim)) / np.sqrt(dim)
    queries = (queries / np.linalg.norm(queries, axis=1, keepdims=True)).astype(np.float32)
    with tempfile.TemporaryDirectory() as tmp:
        f = Path(tmp) / "categories.json"
        f.write_text(json.dumps(groups), encoding="utf-8")
        matcher = tri_ia.Groups(f)
        expected = [matcher.match(q) for q in queries]
    return {"clusterings": cases,
            "matching": {"groups": groups, "queries": queries.tolist(),
                         "expected": [list(e) if e else None for e in expected]}}


def main() -> None:
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    sys.path.insert(0, str(Path(sys.argv[1]).expanduser().resolve()))
    import tri_ia
    import tri_commun
    import tri_photos as tp
    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "planner.json").write_text(json.dumps(planner_cases(tp, tri_commun)), encoding="utf-8")
    (OUT / "clustering.json").write_text(json.dumps(clustering_cases(tri_ia)),
                                         encoding="utf-8")
    print(f"Fixtures written to {OUT}")


if __name__ == "__main__":
    main()

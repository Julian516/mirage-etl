#!/usr/bin/env python3
"""merge-crack.py — fusion des résultats du cassage réparti par table.

Usage: merge-crack.py JOB_DIR

Après le srun (une tâche rcrack par worker, chacun sur SA table, corpus
complet), reconstruit la vue globale de l'étape crack :

  crack/results.csv   mode corpus : union des crack/worker-*/results.csv
                      (« found » gagne, lignes 1..N identiques partout)
  crack/metrics.json  agrégation des crack/worker-*/metrics.json
                      (rcng.run.v1 : sommes des compteurs, wall_seconds =
                      max, targets_found = union, tables_requested = workers)
  crack/rcrack.log    concaténation des journaux des workers
  crack/results.txt   mode -l : plaintexts trouvés extraits des journaux

Sortie : 0 si la fusion est cohérente, 1 sinon. Rien n'est publié sur
incohérence (lignes différentes entre workers, métriques absentes, mélange
de modes…) — l'étape crack est alors FAILED.
"""

import json
import re
import sys
from pathlib import Path

RE_PLAINTEXT_OF = re.compile(r"plaintext of ([0-9a-f]{64}) is (\S+)")

FOUND, MISSING = "found", "missing"


def die(message):
    print(f"merge-crack: erreur: {message}", file=sys.stderr)
    sys.exit(1)


def read_text(path):
    try:
        return Path(path).read_text(encoding="utf-8", errors="replace")
    except OSError:
        return ""


def load_json(path):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return None


def write_atomic(path, content):
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_text(content, encoding="utf-8")
    tmp.replace(path)


def parse_results(text):
    """Lignes (row,status) de results.csv, en-tête retiré s'il existe.

    Retourne None si le format est incohérent."""
    rows = []
    for line in text.splitlines():
        line = line.strip()
        if not line:
            continue
        part = line.split(",", 1)
        if len(part) != 2:
            return None
        rows.append((part[0].strip(), part[1].strip()))
    if rows and rows[0] == ("row", "status"):
        rows = rows[1:]
    return rows


def validate_rows(name, rows):
    """Vérifie la forme d'un results.csv de worker : lignes 1..N séquentielles,
    statuts connus. Retourne les lignes validées ou None."""
    if not rows:
        die(f"{name}/results.csv vide ou incohérent")
    if any(not row.isdigit() for row, _ in rows):
        die(f"{name}/results.csv : numéros de ligne non numériques")
    indexes = [int(row) for row, _ in rows]
    if indexes != list(range(1, len(rows) + 1)):
        die(f"{name}/results.csv : numéros non séquentiels")
    if any(status not in (FOUND, MISSING) for _, status in rows):
        die(f"{name}/results.csv : statuts inconnus")
    return rows


def aggregate_metrics(worker_dirs, corpus_mode, union_found, total_rows):
    """Agrégat rcng.run.v1 des métriques des workers."""
    merged = None
    counters = {}
    wall, cpu, rss = 0.0, 0.0, 0
    status = "success"
    for wdir in worker_dirs:
        data = load_json(wdir / "metrics.json")
        if data is None:
            die(f"{wdir.name}/metrics.json absent ou JSON invalide")
        if data.get("schema") != "rcng.run.v1":
            die(f"{wdir.name}/metrics.json : schéma inattendu {data.get('schema')!r}")
        if data.get("status") != "success":
            status = "partial"
        if merged is None:
            merged = dict(data)
        for key, value in (data.get("counters") or {}).items():
            if isinstance(value, (int, float)):
                counters[key] = counters.get(key, 0) + value
        wall = max(wall, data.get("wall_seconds") or 0.0)
        cpu += data.get("cpu_seconds") or 0.0
        rss = max(rss, data.get("peak_rss_bytes") or 0)
    merged["status"] = status
    merged["wall_seconds"] = wall
    merged["cpu_seconds"] = cpu
    merged["peak_rss_bytes"] = rss
    counters["tables_requested"] = len(worker_dirs)
    if corpus_mode:
        counters.update({
            "targets_found": union_found,
            "targets_total": total_rows,
            "rows_processed": total_rows,
        })
    merged["counters"] = counters
    merged["merge"] = {"workers": len(worker_dirs), "rule": "found-wins"}
    return merged


def merge_logs(crack, worker_dirs):
    parts = []
    for wdir in worker_dirs:
        log = read_text(wdir / "rcrack.log")
        if not log:
            die(f"{wdir.name}/rcrack.log absent ou vide")
        parts.append(f"===== {wdir.name} =====\n{log.strip()}\n")
    write_atomic(crack / "rcrack.log", "".join(parts))


def merge_corpus(crack, worker_dirs):
    rows_by_worker = {}
    for wdir in worker_dirs:
        rows = validate_rows(wdir.name, parse_results(read_text(wdir / "results.csv")))
        rows_by_worker[wdir.name] = rows
    reference = rows_by_worker[worker_dirs[0].name]
    for wdir in worker_dirs:
        if [r[0] for r in rows_by_worker[wdir.name]] != [r[0] for r in reference]:
            die(f"{wdir.name}/results.csv : lignes différentes des autres workers")
    union = [
        (row, FOUND if any(rows_by_worker[wdir.name][k][1] == FOUND
                           for wdir in worker_dirs) else MISSING)
        for k, (row, _) in enumerate(reference)
    ]
    union_found = sum(1 for _, status in union if status == FOUND)
    lines = ["row,status"] + [f"{row},{status}" for row, status in union]
    write_atomic(crack / "results.csv", "\n".join(lines) + "\n")
    merged = aggregate_metrics(worker_dirs, corpus_mode=True,
                               union_found=union_found, total_rows=len(union))
    write_atomic(crack / "metrics.json", json.dumps(merged, indent=2) + "\n")
    merge_logs(crack, worker_dirs)
    print(f"merge-crack: corpus {len(union)} lignes, "
          f"{union_found} found (union de {len(worker_dirs)} workers)")


def merge_hashfile(crack, worker_dirs):
    plaintexts = set()
    for wdir in worker_dirs:
        log = read_text(wdir / "rcrack.log")
        if not log:
            die(f"{wdir.name}/rcrack.log absent ou vide")
        for match in RE_PLAINTEXT_OF.finditer(log):
            plaintexts.add(match.group(2))
    merge_logs(crack, worker_dirs)
    if plaintexts:
        write_atomic(crack / "results.txt", "\n".join(sorted(plaintexts)) + "\n")
    merged = aggregate_metrics(worker_dirs, corpus_mode=False,
                               union_found=len(plaintexts), total_rows=0)
    write_atomic(crack / "metrics.json", json.dumps(merged, indent=2) + "\n")
    print(f"merge-crack: -l {len(plaintexts)} plaintexts trouvés "
          f"(union de {len(worker_dirs)} workers)")


def main():
    if len(sys.argv) != 2:
        die("usage: merge-crack.py JOB_DIR")
    job = Path(sys.argv[1])
    crack = job / "crack"
    if not crack.is_dir():
        die(f"{crack} absent")

    metadata = load_json(job / "metadata.json")
    if metadata is None:
        die("metadata.json absent ou JSON invalide")
    workers = int(metadata.get("workers", 0))
    if workers < 1:
        die("champ workers invalide dans metadata.json")

    worker_dirs = sorted(
        p for p in crack.iterdir()
        if p.is_dir() and p.name.startswith("worker-") and p.name[7:].isdigit()
    )
    if len(worker_dirs) != workers:
        die(f"{len(worker_dirs)} crack/worker-* présents, {workers} attendus")

    with_results = [d for d in worker_dirs if (d / "results.csv").is_file()]
    if with_results and len(with_results) != len(worker_dirs):
        die("mélange de modes dans crack/ (results.csv présent chez certains "
            "workers seulement)")

    if with_results:
        merge_corpus(crack, worker_dirs)
    else:
        merge_hashfile(crack, worker_dirs)


if __name__ == "__main__":
    main()

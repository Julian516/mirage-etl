#!/usr/bin/env python3
"""check-campaign.py — contrôle de cohérence d'une campagne MIRAGE.

Usage:
    check-campaign.py CAMPAIGN_DIR [--native] [--bin-dir DIR]
        [--tolerance PCT] [--out-check PATH] [--out-report PATH]

Sortie : 0 si tous les contrôles passent (FAIL=0), 1 sinon.
Écrit :
    report/check-report.json     (schéma mirage.check.v1, contrôles détaillés)
    report/campaign-report.json  (agrégats de campagne)

Les contrôles reposent sur les formats du moteur durci (branche
audit/prod-hardening-20261210, commit 8068409) : manifestes
rcng-params-v1, seals rt-seal-v3, métriques rcng.run.v1, checkpoint
corpus rt-corpus-v1. La vérification cryptographique est déléguée au
moteur (rtsort --verify, rcrack --check-corpus) via --native.
"""

import argparse
import hashlib
import json
import re
import subprocess
import sys
from datetime import datetime, timezone
from pathlib import Path

OK, FAIL, SKIP = "ok", "fail", "skip"

RE_PROGRESS = re.compile(r"(\d+)/(\d+) chains \| ([\d.]+) chains/s")
RE_UNIQUE_HASHED = re.compile(r"Unique hashed candidates : (\d+)")
RE_HASHED_COVERAGE = re.compile(r"Hashed coverage : ([\d.]+)%")
RE_POSITIONS = re.compile(r"Total positions : (\d+)")
RE_UNIQUE = re.compile(r"Unique candidates : (\d+)")
RE_REVISITS = re.compile(r"Revisits : (\d+)")
RE_COVERAGE = re.compile(r"Coverage : ([\d.]+)%")
RE_FOUND = re.compile(r"plaintext found:\s+(\d+) of (\d+)")
RE_CRYPT = re.compile(r"total cryptanalysis time:\s+([\d.]+) s")
RE_WALK = re.compile(r"total chain walk step:\s+(\d+)")
RE_FALSE_ALARM = re.compile(r"total false alarm:\s+(\d+)")
RE_FALSE_STEPS = re.compile(r"total chain walk step due to false alarm:\s+(\d+)")
RE_PLAINTEXT_OF = re.compile(r"plaintext of ([0-9a-f]{64}) is (\S+)")
RE_RESULT_LINE = re.compile(r"^[0-9a-f]{64}\s+(\S+)\s+hex:")


def sha256_file(path):
    digest = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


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


def charset_content(name, charset_file):
    """Contenu brut de l'alphabet, comme le moteur le charge (LoadCharset)."""
    if name == "byte":
        return bytes(range(256))
    text = read_text(charset_file)
    match = re.search(
        r"(?m)^\s*" + re.escape(name) + r"\s*=\s*\[([^\]]*)\]\s*$", text
    )
    return match.group(1).encode() if match else None


def charset_size(name, charset_file):
    content = charset_content(name, charset_file)
    return len(content) if content is not None else None


def charset_fingerprint(name, charset_file):
    """Empreinte du moteur : SHA-256 du contenu de l'alphabet, pas du fichier."""
    content = charset_content(name, charset_file)
    return hashlib.sha256(content).hexdigest() if content is not None else None


class Checker:
    def __init__(self, job, native, bin_dir, tolerance, legacy=False):
        self.job = Path(job)
        self.native = native
        self.bin_dir = bin_dir
        self.tolerance = tolerance
        self.legacy = legacy
        self.checks = []
        self.metadata = load_json(self.job / "metadata.json")

    def add(self, check_id, name, status, detail):
        self.checks.append(
            {"id": check_id, "name": name, "status": status, "detail": detail}
        )

    def ok(self, check_id, name, detail=""):
        self.add(check_id, name, OK, detail)

    def fail(self, check_id, name, detail):
        self.add(check_id, name, FAIL, detail)

    def skip(self, check_id, name, detail):
        self.add(check_id, name, SKIP, detail)

    # --- helpers ---

    def table_name(self, i, count):
        m = self.metadata
        return (
            f"{m['algorithm']}_{m['charset']}#{m['plaintext_min']}-{m['plaintext_max']}"
            f"_{m['index']}_{m['chain_length']}x{m['chains_per_worker']}_0"
            f".start{i * count}.rt"
        )

    def space(self):
        name = self.metadata.get("charset")
        charset_file = self.job / "charset.txt"
        if not charset_file.is_file() and self.legacy:
            charset_file = self.job / "worker-0" / "charset.txt"
        if not name or not charset_file.is_file():
            return None
        size = charset_size(name, charset_file)
        if size is None:
            return None
        lo = int(self.metadata.get("plaintext_min", 1))
        hi = int(self.metadata.get("plaintext_max", lo))
        return sum(size ** length for length in range(lo, hi + 1))

    def parse_seal(self, path):
        """Dernier bloc de seal (.integrity). Le tri publie
        « avant\nor\naprès » pendant la fenêtre de transition."""
        text = read_text(path)
        if not text:
            return None
        for block in reversed(text.split("or\n")):
            lines = [line for line in block.splitlines() if line]
            if not lines or lines[0] not in ("rt-seal-v2", "rt-seal-v3"):
                continue
            fields = {}
            for line in lines[2:]:
                if "=" in line:
                    key, value = line.split("=", 1)
                    fields[key] = value
            return {
                "version": lines[0],
                "fingerprint": lines[1] if len(lines) > 1 else "",
                "fields": fields,
            }
        return None

    # --- contrôles ---

    def check_metadata(self):
        m = self.metadata
        if m is None:
            self.fail("metadata.load", "metadata.json", "absent ou JSON invalide")
            return False
        required = [
            "campaign_id", "algorithm", "charset", "plaintext_min",
            "plaintext_max", "index", "chain_length", "chains_per_worker",
            "threads_per_worker", "workers", "coverage",
        ]
        if self.legacy:
            # Anciennes campagnes : min/max/indice dérivés (scripts codés en dur 5-5, indice 0)
            if "plaintext_min" not in m and "plaintext_length" in m:
                m["plaintext_min"] = m["plaintext_max"] = m["plaintext_length"]
            m.setdefault("index", 0)
        missing = [k for k in required if k not in m]
        if missing:
            self.fail("metadata.fields", "champs metadata.json",
                      "manquants: " + ", ".join(missing))
            return False
        self.ok("metadata.fields", "champs metadata.json",
                f"workers={m['workers']}, chains/worker={m['chains_per_worker']}, "
                f"chaîne={m['chain_length']}, alphabet={m['charset']}")
        if m.get("engine", {}).get("git_commit"):
            self.ok("metadata.engine", "versionnage moteur",
                    f"commit {m['engine']['git_commit']} "
                    f"({m['engine'].get('git_branch') or 'branche inconnue'})")
        else:
            self.skip("metadata.engine", "versionnage moteur",
                      "aucun commit git enregistré (dépôt indisponible)")
        bins = m.get("binaries_sha256", {})
        known = [f"{t}_sha256" for t in ("rtgen", "rtsort", "rcrack", "rtdump")]
        present = [k for k in known if bins.get(k)]
        if len(present) == 4:
            self.ok("metadata.binaries", "empreintes des binaires",
                    "rtgen/rtsort/rcrack/rtdump enregistrés")
        else:
            self.fail("metadata.binaries", "empreintes des binaires",
                      f"manquantes: {sorted(set(known) - set(present))}")
        return True

    def check_statuses(self):
        for step in ("gen", "sort", "crack"):
            status_file = self.job / f"status-{step}"
            exec_file = self.job / f"execution-{step}.json"
            if not status_file.is_file():
                if self.legacy or step == "crack":
                    self.skip(f"status.{step}.file", f"status-{step}",
                              "fichier absent" + (" (structure antérieure ?)" if self.legacy else
                                                  " — étape crack non exécutée (campagne partielle)"))
                else:
                    self.fail(f"status.{step}.file", f"status-{step}", "fichier absent")
                continue
            state = status_file.read_text().strip()
            if step in ("gen", "sort", "crack") and state != "COMPLETED":
                self.fail(f"status.{step}.value", f"status-{step}",
                          f"'{state}' (attendu COMPLETED)")
                continue
            self.ok(f"status.{step}.value", f"status-{step}", state)
            exec_data = load_json(exec_file)
            if exec_data is None:
                self.fail(f"status.{step}.execution", f"execution-{step}.json",
                          "absent ou JSON invalide")
                continue
            if exec_data.get("status") != state:
                self.fail(f"status.{step}.execution", f"execution-{step}.json",
                          f"statut '{exec_data.get('status')}' ≠ '{state}'")
                continue
            if exec_data.get("exit_code") != 0:
                self.fail(f"status.{step}.execution", f"execution-{step}.json",
                          f"exit_code={exec_data.get('exit_code')}")
                continue
            self.ok(f"status.{step}.execution", f"execution-{step}.json",
                    f"exit_code={exec_data['exit_code']}, "
                    f"elapsed={exec_data.get('elapsed_seconds')} s")

    def check_generation(self):
        m = self.metadata
        workers = int(m["workers"])
        count = int(m["chains_per_worker"])
        length = int(m["chain_length"])
        space = self.space()
        if space is None:
            self.skip("gen.space", "espace étudié",
                      "charset.txt absent de la campagne : couverture non contrôlée")
        total_unique = 0
        total_hashed = 0
        rates = []
        for i in range(workers):
            tag = f"worker-{i}"
            wdir = self.job / tag
            if not wdir.is_dir():
                self.fail(f"gen.{tag}.dir", tag, "dossier absent")
                continue
            table = self.table_name(i, count)
            tpath = wdir / table
            if not tpath.is_file():
                self.fail(f"gen.{tag}.table", f"{tag}/{table}", "table absente")
                continue
            charset_txt = wdir / "charset.txt"
            if not charset_txt.is_file():
                self.fail(f"gen.{tag}.charset", f"{tag}/charset.txt", "absent")
            # Manifeste de génération (rcng-params-v1)
            params_path = Path(str(tpath) + ".params")
            if not params_path.is_file():
                self.fail(f"gen.{tag}.params", f"{tag}/{table}.params",
                          "absent — format antérieur au durcissement ?")
            else:
                params = read_text(params_path)
                lines = params.splitlines()
                if lines[:1] != ["rcng-params-v1"]:
                    self.fail(f"gen.{tag}.params", f"{tag}/{table}.params",
                              "en-tête rcng-params-v1 absent")
                else:
                    fields = dict(
                        line.split("=", 1)
                        for line in lines[1:]
                        if "=" in line
                    )
                    start = fields.get("start")
                    expected_start = str(i * count)
                    if start != expected_start:
                        self.fail(f"gen.{tag}.params", f"{tag}/{table}.params",
                                  f"start={start} (attendu {expected_start})")
                    else:
                        self.ok(f"gen.{tag}.params", f"{tag}/{table}.params",
                                f"start={start}")
                    if charset_txt.is_file():
                        expected_fp = charset_fingerprint(m["charset"], charset_txt)
                        if expected_fp is None:
                            self.skip(f"gen.{tag}.params", f"{tag}/{table}.params",
                                      "alphabet non résoluble : empreinte non contrôlée")
                        elif fields.get("charset") != expected_fp:
                            self.fail(f"gen.{tag}.params", f"{tag}/{table}.params",
                                      "empreinte de l'alphabet ≠ charset.txt actuel")
                        else:
                            self.ok(f"gen.{tag}.params", f"{tag}/{table}.params",
                                    "empreinte de l'alphabet cohérente")
            # Seal de génération (rt-seal-v3 attendu après durcissement).
            # NB : rtsort réécrit le seal en v2 lors du tri ; les preuves v3
            # (start, empreinte de l'alphabet) restent dans .params.
            seal_path = Path(str(tpath) + ".integrity")
            seal = self.parse_seal(seal_path)
            if seal is None:
                self.fail(f"gen.{tag}.seal", f"{tag}/{table}.integrity",
                          "absent ou invalide")
            elif seal["version"] not in ("rt-seal-v2", "rt-seal-v3"):
                self.fail(f"gen.{tag}.seal", f"{tag}/{table}.integrity",
                          f"version inconnue {seal['version']}")
            elif seal["fingerprint"] != sha256_file(tpath):
                self.fail(f"gen.{tag}.seal", f"{tag}/{table}.integrity",
                          "empreinte ≠ contenu actuel de la table")
            elif seal["version"] == "rt-seal-v3":
                start_line = seal["fields"].get("start")
                if start_line != str(i * count):
                    self.fail(f"gen.{tag}.seal", f"{tag}/{table}.integrity",
                              f"start={start_line} (attendu {i * count})")
                else:
                    self.ok(f"gen.{tag}.seal", f"{tag}/{table}.integrity",
                            f"start={start_line}")
                if charset_txt.is_file():
                    expected_fp = charset_fingerprint(m["charset"], charset_txt)
                    if expected_fp is None:
                        self.skip(f"gen.{tag}.seal", f"{tag}/{table}.integrity",
                                  "alphabet non résoluble : charset non contrôlé")
                    elif seal["fields"].get("charset") != expected_fp:
                        self.fail(f"gen.{tag}.seal", f"{tag}/{table}.integrity",
                                  "charset du seal ≠ alphabet actuel")
                    else:
                        self.ok(f"gen.{tag}.seal", f"{tag}/{table}.integrity",
                                "charset du seal cohérent")
            else:
                # v2 : écrit par rtsort après le tri (charset = sha256 du fichier)
                file_fp = sha256_file(charset_txt) if charset_txt.is_file() else None
                if file_fp is None or seal["fields"].get("charset") != file_fp:
                    self.fail(f"gen.{tag}.seal", f"{tag}/{table}.integrity",
                              "charset du seal v2 ≠ charset.txt")
                else:
                    self.ok(f"gen.{tag}.seal", f"{tag}/{table}.integrity",
                            "seal v2 (réécrit par rtsort) cohérent ; "
                            "preuves v3 conservées dans .params")
            if m["algorithm"].startswith("argon2id"):
                if not Path(str(tpath) + ".argon2").is_file():
                    self.fail(f"gen.{tag}.argon2", f"{tag}/{table}.argon2",
                              "sidecar profil argon2id absent")
                else:
                    self.ok(f"gen.{tag}.argon2", f"{tag}/{table}.argon2", "présent")
            # Journaux et arithmétique
            log = read_text(wdir / "rtgen.log")
            stats = {}
            for pattern, key in (
                (RE_UNIQUE_HASHED, "unique_hashed"),
                (RE_HASHED_COVERAGE, "hashed_coverage"),
                (RE_POSITIONS, "positions"),
                (RE_UNIQUE, "unique"),
                (RE_REVISITS, "revisits"),
                (RE_COVERAGE, "coverage"),
            ):
                match = pattern.search(log)
                if match:
                    stats[key] = float(match.group(1))
            progress = RE_PROGRESS.findall(log)
            if not progress:
                self.fail(f"gen.{tag}.log", f"{tag}/rtgen.log",
                          "aucune ligne de progression")
            else:
                completed = int(progress[-1][0])
                target = int(progress[-1][1])
                rates.append(float(progress[-1][2]))
                if completed != target or target != count:
                    self.fail(f"gen.{tag}.log", f"{tag}/rtgen.log",
                              f"chaînes {completed}/{target} (attendu {count}/{count})")
                else:
                    self.ok(f"gen.{tag}.log", f"{tag}/rtgen.log",
                            f"{completed}/{count} chaînes, {rates[-1]:.2f} chaînes/s")
            positions = stats.get("positions")
            unique = stats.get("unique")
            revisits = stats.get("revisits")
            if None not in (positions, unique, revisits):
                if positions != count * length:
                    self.fail(f"gen.{tag}.arith", f"{tag} positions",
                              f"{positions} ≠ {count}×{length}={count * length}")
                elif int(unique) + int(revisits) != int(positions):
                    self.fail(f"gen.{tag}.arith", f"{tag} arithmétique",
                              f"unique+revisits ({int(unique)}+{int(revisits)}) ≠ positions ({int(positions)})")
                else:
                    self.ok(f"gen.{tag}.arith", f"{tag} arithmétique",
                            f"positions={int(positions)}, unique={int(unique)}, revisits={int(revisits)}")
                total_unique += int(unique)
                total_hashed += int(stats.get("unique_hashed", 0))
                if space:
                    for key, label, value in (
                        ("coverage", "couverture", unique),
                        ("hashed_coverage", "couverture hachée", stats.get("unique_hashed")),
                    ):
                        if value is None:
                            continue
                        computed = 100.0 * value / space
                        logged = stats.get(key)
                        if logged is None:
                            continue
                        if abs(computed - logged) > self.tolerance:
                            self.fail(f"gen.{tag}.{key}", f"{tag} {label}",
                                      f"journal={logged:.6f}%, calculé={computed:.6f}%")
                        else:
                            self.ok(f"gen.{tag}.{key}", f"{tag} {label}",
                                    f"{logged:.6f}%")
            # Métriques JSON (rcng.run.v1)
            metrics = load_json(wdir / "metrics.json")
            if metrics is None:
                if self.legacy:
                    self.skip(f"gen.{tag}.metrics", f"{tag}/metrics.json",
                              "télémétrie native absente (antérieure à la normalisation)")
                else:
                    self.fail(f"gen.{tag}.metrics", f"{tag}/metrics.json",
                              "absent ou JSON invalide")
            elif metrics.get("schema") != "rcng.run.v1":
                self.fail(f"gen.{tag}.metrics", f"{tag}/metrics.json",
                          f"schéma inattendu: {metrics.get('schema')}")
            elif metrics.get("status") != "success":
                self.fail(f"gen.{tag}.metrics", f"{tag}/metrics.json",
                          f"statut '{metrics.get('status')}'")
            else:
                counters = metrics.get("counters", {})
                params = metrics.get("parameters", {})
                mismatches = []
                resumed = counters.get("chains_resumed", 0)
                completed = counters.get("chains_completed", count)
                if params.get("start_chain") != str(i * count):
                    mismatches.append(f"start_chain={params.get('start_chain')}")
                if params.get("chains_target") != str(count):
                    mismatches.append(f"chains_target={params.get('chains_target')}")
                if resumed + completed != count:
                    mismatches.append(
                        f"chains_resumed({resumed}) + chains_completed({completed}) ≠ {count}"
                    )
                if unique is not None and counters.get("unique_visited", unique) != int(unique):
                    mismatches.append(f"unique_visited={counters.get('unique_visited')}")
                if revisits is not None and counters.get("revisits", revisits) != int(revisits):
                    mismatches.append(f"revisits={counters.get('revisits')}")
                if positions is not None and counters.get("positions_visited", positions) != int(positions):
                    mismatches.append(f"positions_visited={counters.get('positions_visited')}")
                if mismatches:
                    self.fail(f"gen.{tag}.metrics", f"{tag}/metrics.json",
                              "incohérences: " + ", ".join(mismatches))
                else:
                    self.ok(f"gen.{tag}.metrics", f"{tag}/metrics.json",
                            "compteurs cohérents avec rtgen.log")
        if rates:
            self.ok("gen.rate", "débit agrégé",
                    f"{sum(rates):.2f} chaînes/s sur {workers} workers")
        if space:
            self.ok("gen.coverage.total", "couverture agrégée",
                    f"unique={total_unique}/{space} = {100.0 * total_unique / space:.6f}%")

    def check_sort(self):
        m = self.metadata
        workers = int(m["workers"])
        count = int(m["chains_per_worker"])
        sorted_count = 0
        for i in range(workers):
            tag = f"worker-{i}"
            wdir = self.job / tag
            table = self.table_name(i, count)
            tpath = wdir / table
            sort_log_path = wdir / "sort.log"
            verify_log_path = wdir / "sort-verify.log"
            if sort_log_path.is_file():
                sorted_count += 1
                self.ok(f"sort.{tag}.log", f"{tag}/sort.log",
                        "tri effectué (le moteur actuel est silencieux : journal vide attendu)")
            elif verify_log_path.is_file():
                self.ok(f"sort.{tag}.verify", f"{tag}/sort-verify.log",
                        "vérification seule")
            elif self.legacy and any(self.job.glob("sorted-*")):
                self.skip(f"sort.{tag}.log", f"{tag}",
                          "tri dans l'ancienne structure (sorted-*/)")
                continue
            else:
                self.fail(f"sort.{tag}.log", f"{tag}", "ni sort.log ni sort-verify.log")
            metrics_data = None
            metrics_name = None
            for candidate in ("sort-metrics.json", "sort-verify-metrics.json"):
                loaded = load_json(wdir / candidate)
                if loaded is not None:
                    metrics_data = loaded
                    metrics_name = candidate
                    break
            if metrics_data is None:
                self.fail(f"sort.{tag}.metrics", f"{tag}/sort-metrics.json", "absent")
            elif metrics_data.get("schema") != "rcng.run.v1" or metrics_data.get("status") != "success":
                self.fail(f"sort.{tag}.metrics", f"{tag}/{metrics_name}",
                          f"statut '{metrics_data.get('status')}'")
            else:
                counters = metrics_data.get("counters", {})
                records_in = counters.get("records_input", 0)
                published = counters.get("records_published", 0)
                already = counters.get("records_already_published", 0)
                if published + already != records_in:
                    self.fail(f"sort.{tag}.metrics", f"{tag}/{metrics_name}",
                              f"records publiés {published}+{already} ≠ {records_in}")
                else:
                    self.ok(f"sort.{tag}.metrics", f"{tag}/{metrics_name}",
                            f"records={records_in}")
            # Le seal doit être cohérent avec la table triée (réécrit par rtsort ;
            # le moteur actuel publie alors un seal v2)
            seal = self.parse_seal(Path(str(tpath) + ".integrity"))
            if seal is None:
                self.fail(f"sort.{tag}.seal", f"{tag}/{table}.integrity",
                          "absent ou invalide")
            elif seal["version"] not in ("rt-seal-v2", "rt-seal-v3"):
                self.fail(f"sort.{tag}.seal", f"{tag}/{table}.integrity",
                          f"version inconnue {seal['version']}")
            elif seal["fingerprint"] != sha256_file(tpath):
                self.fail(f"sort.{tag}.seal", f"{tag}/{table}.integrity",
                          "empreinte ≠ table triée (seal non réécrit)")
            else:
                self.ok(f"sort.{tag}.seal", f"{tag}/{table}.integrity",
                        f"seal {seal['version']} cohérent avec la table triée")
        if sorted_count == workers:
            self.ok("sort.count", "tables triées", f"{workers}/{workers}")
        elif sorted_count:
            self.fail("sort.count", "tables triées", f"{sorted_count}/{workers}")

    @staticmethod
    def _parse_rcrack_log(text):
        batches = RE_FOUND.findall(text)
        verified = re.findall(r"^verified recovery: (\d+) of (\d+)\b", text, re.MULTILINE)
        if not batches or len(verified) > 1:
            return None
        if not verified and len(batches) != 1:
            return None
        found, total = verified[0] if verified else batches[0]

        stats = {}
        for pattern, key in (
                (RE_CRYPT, "cryptanalysis"), (RE_WALK, "walk"),
                (RE_FALSE_ALARM, "false_alarm"), (RE_FALSE_STEPS, "false_steps"),
        ):
            values = pattern.findall(text)
            if len(values) != len(batches) and (verified or values):
                return None
            if values:
                if key == "cryptanalysis":
                    stats[key] = f"{sum(map(float, values)):.2f}"
                else:
                    stats[key] = str(sum(map(int, values)))
        return int(found), int(total), stats

    @staticmethod
    def _parse_results_csv(text):
        """Lignes (row,status), en-tête retiré s'il existe. None si incohérent."""
        rows = []
        for line in text.splitlines():
            if not line.strip():
                continue
            part = line.split(",", 1)
            if len(part) != 2:
                return None
            rows.append((part[0].strip(), part[1].strip()))
        if rows and rows[0] == ("row", "status"):
            rows = rows[1:]
        return rows

    def check_crack(self):
        crack_dir = self.job / "crack"
        if not crack_dir.is_dir() and not (self.job / "status-crack").is_file():
            self.skip("crack.absent", "étape crack",
                      "non exécutée — campagne partielle (gen + sort)")
            return
        if (crack_dir / "worker-0").is_dir():
            self._check_crack_distributed(crack_dir)
        else:
            self._check_crack_single(crack_dir)

    def _check_crack_single(self, crack_dir):
        m = self.metadata
        workers = int(m["workers"])
        log = read_text(crack_dir / "rcrack.log")
        if not log:
            self.fail("crack.log", "crack/rcrack.log", "absent ou vide")
            return
        parsed = self._parse_rcrack_log(log)
        if parsed is None:
            self.fail("crack.stats", "statistiques rcrack", "bloc statistics introuvable")
            return
            found, total, stats = parsed
        self.ok("crack.stats", "statistiques rcrack",
                f"trouvés={found}/{total}, cryptanalyse={stats.get('cryptanalysis')} s, "
                f"marches={stats.get('walk')}, fausses alarmes={stats.get('false_alarm')}")
        references = self.job / "references.txt"
        if not references.is_file():
            self.skip("crack.references", "references.txt", "absent (mode -l ?)")
        else:
            refs = [line.strip() for line in read_text(references).splitlines() if line.strip()]
            if total != len(refs):
                self.fail("crack.references", "taille du corpus",
                          f"rcrack={total} ≠ references.txt={len(refs)}")
            else:
                self.ok("crack.references", "taille du corpus", f"{len(refs)} lignes")
        results_csv = crack_dir / "results.csv"
        if not results_csv.is_file():
            self.skip("crack.results", "crack/results.csv", "absent (mode -l ?)")
        else:
            rows = []
            for line in read_text(results_csv).splitlines():
                if not line.strip():
                    continue
                part = line.split(",", 1)
                if len(part) == 2:
                    rows.append((part[0].strip(), part[1].strip()))
            if not rows:
                self.fail("crack.results", "crack/results.csv", "vide")
            else:
                header_ok = rows[0][0] == "row" and rows[0][1] == "status"
                data = rows[1:] if header_ok else rows
                bad = [r for r in data if r[1] not in ("found", "missing")]
                found_rows = sum(1 for r in data if r[1] == "found")
                indexes = [int(r[0]) for r in data if r[0].isdigit()]
                if bad:
                    self.fail("crack.results", "crack/results.csv",
                              f"statuts inconnus: {bad[:3]}")
                elif indexes != list(range(1, len(data) + 1)):
                    self.fail("crack.results", "crack/results.csv",
                              "numéros de ligne non séquentiels")
                elif len(data) != total:
                    self.fail("crack.results", "crack/results.csv",
                              f"{len(data)} lignes ≠ {total}")
                elif found_rows != found:
                    self.fail("crack.results", "crack/results.csv",
                              f"found={found_rows} ≠ {found} (journal)")
                else:
                    self.ok("crack.results", "crack/results.csv",
                            f"{len(data)} lignes, {found_rows} found, {len(data) - found_rows} missing")
        state = crack_dir / "results.csv.state"
        if not state.is_file():
            self.skip("crack.state", "crack/results.csv.state", "absent")
        else:
            if read_text(state).splitlines()[:1] != ["rt-corpus-v1"]:
                self.fail("crack.state", "crack/results.csv.state",
                          "en-tête rt-corpus-v1 absent")
            else:
                self.ok("crack.state", "crack/results.csv.state", "checkpoint rt-corpus-v1")
        # Section result du journal : chaque ligne doit être <notfound> ou un plaintext connu
        result_lines = [m.group(1) for m in RE_RESULT_LINE.finditer(log)]
        if result_lines:
            if len(result_lines) != total:
                self.fail("crack.result", "section result",
                          f"{len(result_lines)} lignes ≠ {total}")
            else:
                found_here = [t for t in result_lines if t != "<notfound>"]
                if len(found_here) != found:
                    self.fail("crack.result", "section result",
                              f"trouvés={len(found_here)} ≠ {found}")
                elif references.is_file():
                    ref_set = set(
                        line.strip() for line in read_text(references).splitlines() if line.strip()
                    )
                    foreign = [p for p in found_here if p not in ref_set]
                    if foreign:
                        self.fail("crack.result", "plaintexts trouvés",
                                  f"absents du corpus: {foreign[:3]}")
                    else:
                        self.ok("crack.result", "plaintexts trouvés",
                                f"{len(found_here)}/{total} présents dans references.txt")
        # Métriques crack
        metrics = load_json(crack_dir / "metrics.json")
        if metrics is None:
            self.fail("crack.metrics", "crack/metrics.json", "absent ou JSON invalide")
        elif metrics.get("schema") != "rcng.run.v1" or metrics.get("status") != "success":
            self.fail("crack.metrics", "crack/metrics.json",
                      f"statut '{metrics.get('status')}'")
        else:
            counters = metrics.get("counters", {})
            mismatches = []
            if counters.get("targets_found", found) != found:
                mismatches.append(f"targets_found={counters.get('targets_found')}")
            if counters.get("targets_total", total) != total:
                mismatches.append(f"targets_total={counters.get('targets_total')}")
            if counters.get("rows_processed", total) != total:
                mismatches.append(f"rows_processed={counters.get('rows_processed')}")
            if counters.get("tables_requested", workers) != workers:
                mismatches.append(f"tables_requested={counters.get('tables_requested')}")
            walk = stats.get("walk")
            if walk and counters.get("candidate_walk_hashes", walk) != int(walk):
                mismatches.append(f"candidate_walk_hashes={counters.get('candidate_walk_hashes')}")
            alarm = stats.get("false_alarm")
            if alarm and counters.get("false_alarms", alarm) != int(alarm):
                mismatches.append(f"false_alarms={counters.get('false_alarms')}")
            steps = stats.get("false_steps")
            if steps and counters.get("false_alarm_hashes", steps) != int(steps):
                mismatches.append(f"false_alarm_hashes={counters.get('false_alarm_hashes')}")
            if mismatches:
                self.fail("crack.metrics", "crack/metrics.json",
                          "incohérences: " + ", ".join(mismatches))
            else:
                self.ok("crack.metrics", "crack/metrics.json",
                        f"compteurs cohérents avec le journal ({found}/{total})")

    def _check_crack_distributed(self, crack_dir):
        """Cassage réparti : une tâche rcrack par worker (sa table), fusion
        « found gagne » par merge-crack.py. Contrôle chaque worker puis la
        fusion (union des lignes, agrégation des compteurs)."""
        m = self.metadata
        workers = int(m["workers"])
        references = self.job / "references.txt"
        corpus_mode = references.is_file() and m.get("corpus") is not None
        refs = ([line.strip() for line in read_text(references).splitlines()
                 if line.strip()] if references.is_file() else [])
        worker_data = {}
        for i in range(workers):
            tag = f"worker-{i}"
            wdir = crack_dir / tag
            if not wdir.is_dir():
                self.fail(f"crack.{tag}.dir", f"crack/{tag}/", "dossier absent")
                continue
            log = read_text(wdir / "rcrack.log")
            if not log:
                self.fail(f"crack.{tag}.log", f"crack/{tag}/rcrack.log",
                          "absent ou vide")
                continue
            parsed = self._parse_rcrack_log(log)
            if parsed is None:
                self.fail(f"crack.{tag}.stats", f"crack/{tag}/rcrack.log",
                          "bloc statistics introuvable")
                continue
            found, total, stats = parsed
            data = {"found": found, "total": total, "stats": stats}
            worker_data[i] = data
            self.ok(f"crack.{tag}.stats", f"statistiques rcrack {tag}",
                    f"trouvés={found}/{total}, "
                    f"cryptanalyse={stats.get('cryptanalysis')} s, "
                    f"marches={stats.get('walk')}, "
                    f"fausses alarmes={stats.get('false_alarm')}")
            if corpus_mode:
                if total != len(refs):
                    self.fail(f"crack.{tag}.total", f"taille du corpus {tag}",
                              f"rcrack={total} ≠ references.txt={len(refs)}")
                else:
                    self.ok(f"crack.{tag}.total", f"taille du corpus {tag}",
                            f"{len(refs)} lignes")
                rows = self._parse_results_csv(read_text(wdir / "results.csv"))
                if rows is None:
                    self.fail(f"crack.{tag}.results", f"crack/{tag}/results.csv",
                              "absent, vide ou incohérent")
                else:
                    bad = [r for r in rows if r[1] not in ("found", "missing")]
                    found_rows = sum(1 for r in rows if r[1] == "found")
                    indexes = [int(r[0]) for r in rows if r[0].isdigit()]
                    if bad:
                        self.fail(f"crack.{tag}.results", f"crack/{tag}/results.csv",
                                  f"statuts inconnus: {bad[:3]}")
                    elif indexes != list(range(1, len(rows) + 1)):
                        self.fail(f"crack.{tag}.results", f"crack/{tag}/results.csv",
                                  "numéros de ligne non séquentiels")
                    elif len(rows) != total:
                        self.fail(f"crack.{tag}.results", f"crack/{tag}/results.csv",
                                  f"{len(rows)} lignes ≠ {total}")
                    elif found_rows != found:
                        self.fail(f"crack.{tag}.results", f"crack/{tag}/results.csv",
                                  f"found={found_rows} ≠ {found} (journal)")
                    else:
                        data["rows"] = rows
                        self.ok(f"crack.{tag}.results", f"crack/{tag}/results.csv",
                                f"{len(rows)} lignes, {found_rows} found")
                state = wdir / "results.csv.state"
                if not state.is_file():
                    self.skip(f"crack.{tag}.state", f"crack/{tag}/results.csv.state",
                              "absent")
                elif read_text(state).splitlines()[:1] != ["rt-corpus-v1"]:
                    self.fail(f"crack.{tag}.state", f"crack/{tag}/results.csv.state",
                              "en-tête rt-corpus-v1 absent")
                else:
                    self.ok(f"crack.{tag}.state", f"crack/{tag}/results.csv.state",
                            "checkpoint rt-corpus-v1")
            metrics = load_json(wdir / "metrics.json")
            if metrics is None:
                self.fail(f"crack.{tag}.metrics", f"crack/{tag}/metrics.json",
                          "absent ou JSON invalide")
            elif metrics.get("schema") != "rcng.run.v1" or metrics.get("status") != "success":
                self.fail(f"crack.{tag}.metrics", f"crack/{tag}/metrics.json",
                          f"statut '{metrics.get('status')}'")
            else:
                counters = metrics.get("counters", {})
                mismatches = []
                if counters.get("tables_requested", 1) != 1:
                    mismatches.append(f"tables_requested={counters.get('tables_requested')}")
                if corpus_mode:
                    if counters.get("targets_found", found) != found:
                        mismatches.append(f"targets_found={counters.get('targets_found')}")
                    if counters.get("targets_total", total) != total:
                        mismatches.append(f"targets_total={counters.get('targets_total')}")
                    if counters.get("rows_processed", total) != total:
                        mismatches.append(f"rows_processed={counters.get('rows_processed')}")
                walk = stats.get("walk")
                if walk and counters.get("candidate_walk_hashes", walk) != int(walk):
                    mismatches.append(f"candidate_walk_hashes={counters.get('candidate_walk_hashes')}")
                alarm = stats.get("false_alarm")
                if alarm and counters.get("false_alarms", alarm) != int(alarm):
                    mismatches.append(f"false_alarms={counters.get('false_alarms')}")
                steps = stats.get("false_steps")
                if steps and counters.get("false_alarm_hashes", steps) != int(steps):
                    mismatches.append(f"false_alarm_hashes={counters.get('false_alarm_hashes')}")
                if mismatches:
                    self.fail(f"crack.{tag}.metrics", f"crack/{tag}/metrics.json",
                              "incohérences: " + ", ".join(mismatches))
                else:
                    data["metrics"] = metrics
                    self.ok(f"crack.{tag}.metrics", f"crack/{tag}/metrics.json",
                            f"compteurs cohérents avec le journal ({found}/{total})")
            result_lines = [x.group(1) for x in RE_RESULT_LINE.finditer(log)]
            if result_lines:
                if len(result_lines) != total:
                    self.fail(f"crack.{tag}.result", f"section result {tag}",
                              f"{len(result_lines)} lignes ≠ {total}")
                else:
                    found_here = [t for t in result_lines if t != "<notfound>"]
                    if len(found_here) != found:
                        self.fail(f"crack.{tag}.result", f"section result {tag}",
                                  f"trouvés={len(found_here)} ≠ {found}")
                    elif refs:
                        ref_set = set(refs)
                        foreign = [p for p in found_here if p not in ref_set]
                        if foreign:
                            self.fail(f"crack.{tag}.result", f"plaintexts {tag}",
                                      f"absents du corpus: {foreign[:3]}")
                        else:
                            self.ok(f"crack.{tag}.result", f"plaintexts {tag}",
                                    f"{len(found_here)}/{total} présents dans references.txt")
        if not corpus_mode:
            # Mode -l : pas de results.csv — journal fusionné + métriques agrégées
            merged_log = read_text(crack_dir / "rcrack.log")
            if not merged_log:
                self.fail("crack.merge.log", "crack/rcrack.log", "absent ou vide")
            else:
                self.ok("crack.merge.log", "crack/rcrack.log",
                        f"fusion de {len(worker_data)} journaux")
            merged_metrics = load_json(crack_dir / "metrics.json")
            if merged_metrics is None:
                self.fail("crack.merge.metrics", "crack/metrics.json",
                          "absent ou JSON invalide")
            elif merged_metrics.get("schema") != "rcng.run.v1":
                self.fail("crack.merge.metrics", "crack/metrics.json",
                          f"schéma inattendu: {merged_metrics.get('schema')}")
            else:
                self.ok("crack.merge.metrics", "crack/metrics.json",
                        "agrégation rcng.run.v1")
            return
        union = None
        union_ok = True
        for i, data in worker_data.items():
            rows = data.get("rows")
            if rows is None:
                continue
            if union is None:
                union = list(rows)
            elif [r[0] for r in rows] != [r[0] for r in union]:
                union_ok = False
            else:
                for k, r in enumerate(rows):
                    if r[1] == "found":
                        union[k] = (union[k][0], "found")
        union_found = sum(1 for r in union if r[1] == "found") if union else 0
        if union is None:
            self.fail("crack.merge.results", "fusion results.csv",
                      "aucun results.csv de worker exploitable")
        elif not union_ok:
            self.fail("crack.merge.results", "fusion results.csv",
                      "workers avec des lignes différentes — fusion incohérente")
        else:
            merged_rows = self._parse_results_csv(read_text(crack_dir / "results.csv"))
            if merged_rows is None:
                self.fail("crack.merge.results", "crack/results.csv",
                          "absent, vide ou incohérent (fusion non exécutée ?)")
            elif merged_rows != union:
                self.fail("crack.merge.results", "crack/results.csv",
                          "≠ union « found gagne » des workers")
            else:
                self.ok("crack.merge.results", "crack/results.csv",
                        f"union « found gagne » : {union_found} found, "
                        f"{len(union) - union_found} missing")
        merged_log = read_text(crack_dir / "rcrack.log")
        if not merged_log:
            self.fail("crack.merge.log", "crack/rcrack.log", "absent ou vide")
        else:
            self.ok("crack.merge.log", "crack/rcrack.log",
                    f"fusion de {len(worker_data)} journaux")
        merged_metrics = load_json(crack_dir / "metrics.json")
        if merged_metrics is None:
            self.fail("crack.merge.metrics", "crack/metrics.json",
                      "absent ou JSON invalide")
        elif merged_metrics.get("schema") != "rcng.run.v1":
            self.fail("crack.merge.metrics", "crack/metrics.json",
                      f"schéma inattendu: {merged_metrics.get('schema')}")
        else:
            counters = merged_metrics.get("counters", {})

            def sum_stat(key):
                values = [d["stats"].get(key) for d in worker_data.values()]
                if not values or any(v is None for v in values):
                    return None
                return sum(int(v) for v in values)

            mismatches = []
            if union is not None and union_ok:
                if counters.get("targets_found", union_found) != union_found:
                    mismatches.append(f"targets_found={counters.get('targets_found')}")
                if counters.get("targets_total", len(union)) != len(union):
                    mismatches.append(f"targets_total={counters.get('targets_total')}")
                if counters.get("rows_processed", len(union)) != len(union):
                    mismatches.append(f"rows_processed={counters.get('rows_processed')}")
            if counters.get("tables_requested", workers) != workers:
                mismatches.append(f"tables_requested={counters.get('tables_requested')}")
            for key, counter in (("walk", "candidate_walk_hashes"),
                                 ("false_alarm", "false_alarms"),
                                 ("false_steps", "false_alarm_hashes")):
                expected = sum_stat(key)
                if expected is not None and counters.get(counter, expected) != expected:
                    mismatches.append(f"{counter}={counters.get(counter)}")
            if mismatches:
                self.fail("crack.merge.metrics", "crack/metrics.json",
                          "incohérences: " + ", ".join(mismatches))
            else:
                self.ok("crack.merge.metrics", "crack/metrics.json",
                        "agrégation cohérente avec l'union des workers")

    def check_native(self):
        if not self.native:
            return
        m = self.metadata
        workers = int(m["workers"])
        count = int(m["chains_per_worker"])
        rtsort_bin = Path(self.bin_dir) / "rtsort"
        rcrack_bin = Path(self.bin_dir) / "rcrack"
        if not rtsort_bin.is_file() or not rcrack_bin.is_file():
            self.skip("native.binaries", "vérifications natives",
                      f"binaires absents de {self.bin_dir}")
            return
        for i in range(workers):
            tag = f"worker-{i}"
            table = self.table_name(i, count)
            wdir = self.job / tag
            result = subprocess.run(
                [str(rtsort_bin), table, "--verify"],
                cwd=str(wdir), capture_output=True, text=True
            )
            if result.returncode == 0:
                self.ok(f"native.sort.{tag}", f"rtsort --verify {tag}",
                        "table valide")
            else:
                self.fail(f"native.sort.{tag}", f"rtsort --verify {tag}",
                          f"exit {result.returncode}: "
                          f"{(result.stderr or result.stdout).strip()[-200:]}")
        references = self.job / "references.txt"
        if not references.is_file():
            self.skip("native.corpus", "rcrack --check-corpus",
                      "references.txt absent (mode -l ?)")
            return
        result = subprocess.run(
            [str(rcrack_bin), "--check-corpus", "references.txt"],
            cwd=str(self.job), capture_output=True, text=True
        )
        if result.returncode == 0:
            self.ok("native.corpus", "rcrack --check-corpus", "corpus valide")
        else:
            self.fail("native.corpus", "rcrack --check-corpus",
                      f"exit {result.returncode}: "
                      f"{(result.stderr or result.stdout).strip()[-200:]}")

    def campaign_report(self):
        m = self.metadata
        report = {
            "schema": "mirage.campaign-report.v1",
            "campaign_id": m.get("campaign_id"),
            "checked_utc": datetime.now(timezone.utc).isoformat(),
            "engine": m.get("engine", {}),
            "binaries_sha256": m.get("binaries_sha256", {}),
            "steps": {},
            "aggregates": {},
        }
        for step in ("gen", "sort", "crack", "report"):
            exec_data = load_json(self.job / f"execution-{step}.json")
            status = read_text(self.job / f"status-{step}").strip() or None
            report["steps"][step] = {
                "status": status,
                "exit_code": exec_data.get("exit_code") if exec_data else None,
                "elapsed_seconds": exec_data.get("elapsed_seconds") if exec_data else None,
            }
        workers = int(m["workers"])
        count = int(m["chains_per_worker"])
        crack_metrics = load_json(self.job / "crack" / "metrics.json") or {}
        crack_counters = crack_metrics.get("counters", {})
        space = self.space()
        report["aggregates"] = {
            "workers": workers,
            "chains_per_worker": count,
            "total_chains": workers * count,
            "chain_length": m.get("chain_length"),
            "space": space,
            "targets_total": crack_counters.get("targets_total"),
            "targets_found": crack_counters.get("targets_found"),
            "targets_found_pct": (
                round(100.0 * crack_counters["targets_found"] / crack_counters["targets_total"], 4)
                if crack_counters.get("targets_total") else None
            ),
            "false_alarms": crack_counters.get("false_alarms"),
            "crack_wall_seconds": crack_metrics.get("wall_seconds"),
            "crack_peak_rss_bytes": crack_metrics.get("peak_rss_bytes"),
        }
        return report

    def run(self):
        if not self.check_metadata():
            return self.finish()
        self.check_statuses()
        self.check_generation()
        self.check_sort()
        self.check_crack()
        self.check_native()
        return self.finish()

    def finish(self):
        report = self.campaign_report()
        counts = {OK: 0, FAIL: 0, SKIP: 0}
        for check in self.checks:
            counts[check["status"]] += 1
        payload = {
            "schema": "mirage.check.v1",
            "campaign": str(self.job),
            "checked_utc": datetime.now(timezone.utc).isoformat(),
            "checks": self.checks,
            "summary": {"total": len(self.checks), **counts},
            "campaign_report": report,
        }
        self.out_check = payload
        self.out_report = report
        return 1 if counts[FAIL] else 0


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("campaign_dir")
    parser.add_argument("--native", action="store_true",
                        help="vérifications natives (rtsort --verify, rcrack --check-corpus)")
    parser.add_argument("--legacy", action="store_true",
                        help="campagne antérieure à la normalisation : champs dérivés, "
                             "diagnostic étendu (skip au lieu d'échec sur les artefacts manquants)")
    parser.add_argument("--bin-dir", default="/srv/cluster/mirage/bin")
    parser.add_argument("--tolerance", type=float, default=0.001,
                        help="tolérance en points de pourcentage (défaut 0.001)")
    parser.add_argument("--out-check",
                        help="chemin du rapport de contrôles (défaut CAMPAIGN/report/check-report.json)")
    parser.add_argument("--out-report",
                        help="chemin des agrégats (défaut CAMPAIGN/report/campaign-report.json)")
    args = parser.parse_args()

    checker = Checker(
        Path(args.campaign_dir), args.native, args.bin_dir, args.tolerance,
        legacy=args.legacy,
    )
    code = checker.run()

    out_check = Path(args.out_check) if args.out_check else checker.job / "report" / "check-report.json"
    out_report = Path(args.out_report) if args.out_report else checker.job / "report" / "campaign-report.json"
    out_check.parent.mkdir(parents=True, exist_ok=True)
    out_check.write_text(json.dumps(checker.out_check, indent=2) + "\n")
    out_report.write_text(json.dumps(checker.out_report, indent=2) + "\n")

    counts = checker.out_check["summary"]
    print(f"campagne {checker.job.name}: "
          f"{counts['ok']} ok, {counts['fail']} fail, {counts['skip']} skip")
    for check in checker.checks:
        if check["status"] != OK:
            print(f"  [{check['status']}] {check['id']}: {check['detail']}")
    return code


if __name__ == "__main__":
    sys.exit(main())

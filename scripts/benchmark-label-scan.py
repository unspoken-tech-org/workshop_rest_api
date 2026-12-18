#!/usr/bin/env python3
"""Manual/opt-in benchmark for the label extraction adapter (never runs in CI).

Dataset directory comes from LABEL_SCAN_DATASET_DIR (default: <repo>/label-scan-dataset).
It must contain WebP/JPEG images (*.webp, *.jpg, *.jpeg); each image needs a sibling
JSON file with the same stem and the ground truth, for example
`label-01.webp` + `label-01.json`:

    {
      "brand": "Brastemp",
      "model": "BRM54",
      "labelType": "Purificador de Água",
      "serialNumber": "SN-12345",
      "voltage": "V127",
      "qualityIssue": null
    }

All keys are optional: null or an omitted key means the label has no such value (or the
field is illegible). `voltage` is one of V127, V220, BIVOLT, BATTERY_DC or null.
`qualityIssue` is null, BLURRY, GLARE, TOO_DARK or CUT_OFF.

Real label photos and ground truth belong outside the repositories: keep them in a local
directory ignored by git (the default label-scan-dataset/ is in .gitignore). The
repository only ships this script and synthetic fixtures under scripts/label-scan-fixtures/.

Approval gates checked by this script:
- brand exact >= 95%
- model exact >= 95%
- serial exact >= 90% of the labels that have a serial
- invented serial <= 2% of all labels
- p95 latency <= 10 s (send to response)
- cost per reading reported (usage.cost_micros or usage.cost in USD)

Configuration comes from the same APP_LABEL_SCAN_EXTRACTOR_* variables used by the API:
BASE_URL, API_KEY, MODEL, TIMEOUT (PT9S), REASONING_EFFORT (none), ZDR (true),
TRAINING (false), USER_AGENT (workshop-api), SESSION_HEADER_NAME/VALUE,
MAX_TOKENS (1200), MAX_ATTEMPTS (3), INITIAL_BACKOFF (PT0.5S).
"""

from __future__ import annotations

import argparse
import base64
import json
import os
import re
import statistics
import sys
import time
import unicodedata
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any

IMAGE_SUFFIXES = {".webp", ".jpg", ".jpeg"}
VALID_VOLTAGES = {"V127", "V220", "BIVOLT", "BATTERY_DC", None}
VALID_QUALITY_ISSUES = {None, "BLURRY", "GLARE", "TOO_DARK", "CUT_OFF"}

# Keep in sync with ChatCompletionsLabelExtractor.FIXED_PROMPT in the API.
FIXED_PROMPT = """Você extrai dados de etiquetas de eletrodomésticos e eletrônicos em português do Brasil.
Responda SOMENTE com um objeto JSON no schema solicitado, sem texto extra.
Regras:
- Extraia somente brand, model, labelType, serialNumber e voltage.
- NÃO extraia lote (lot), código do produto (productCode) nem potência (powerWatts).
- Nunca complete um campo de memória, por inferência de catálogo ou conhecimento prévio. Se o campo não estiver visível ou legível na etiqueta, use value null e confidence 0.
- labelType é o tipo do aparelho em português; traduza o texto da etiqueta para português quando estiver em outro idioma (ex.: "Water Flosser" -> "Irrigador Oral").
- voltage deve ser um destes valores: "V127" (110/115/127V), "V220" (220/230V), "BIVOLT" (Bivolt/127-220V), "BATTERY_DC" (pilha/bateria/DC); se ambíguo, use null.
- qualityIssue deve ser null quando a etiqueta estiver legível, ou "BLURRY" (tremida/borrada), "GLARE" (reflexo), "TOO_DARK" (escura demais) ou "CUT_OFF" (cortada/incompleta).
- confidence é um número entre 0 e 1 para cada campo, baseado apenas na legibilidade do valor na imagem.
- Se a imagem não contiver etiqueta legível, retorne todos os values null e qualityIssue conforme o problema.
"""
USER_TEXT = "Extraia os dados da etiqueta na imagem."


def parse_duration_seconds(value: str) -> float:
    """Parses a small ISO-8601 duration such as PT9S, PT0.5S or PT1M."""
    match = re.fullmatch(r"PT([0-9]+(?:\.[0-9]+)?)([SM])", value.strip())
    if not match:
        raise ValueError(f"invalid ISO-8601 duration: {value}")
    amount = float(match.group(1))
    return amount * 60 if match.group(2) == "M" else amount


def env_bool(name: str, default: bool) -> bool:
    raw = os.environ.get(name)
    if raw is None or raw == "":
        return default
    lowered = raw.strip().lower()
    if lowered not in {"true", "false"}:
        raise ValueError(f"{name} must be true or false")
    return lowered == "true"


def response_format() -> dict[str, Any]:
    def string_field() -> dict[str, Any]:
        return {
            "type": "object",
            "additionalProperties": False,
            "required": ["value", "confidence"],
            "properties": {
                "value": {"type": ["string", "null"]},
                "confidence": {"type": "number", "minimum": 0, "maximum": 1},
            },
        }

    return {
        "type": "json_schema",
        "json_schema": {
            "name": "label_extraction",
            "strict": True,
            "schema": {
                "type": "object",
                "additionalProperties": False,
                "required": [
                    "brand",
                    "model",
                    "labelType",
                    "serialNumber",
                    "voltage",
                    "qualityIssue",
                ],
                "properties": {
                    "brand": string_field(),
                    "model": string_field(),
                    "labelType": string_field(),
                    "serialNumber": string_field(),
                    "voltage": {
                        "type": "object",
                        "additionalProperties": False,
                        "required": ["value", "confidence"],
                        "properties": {
                            "value": {
                                "type": ["string", "null"],
                                "enum": ["V127", "V220", "BIVOLT", "BATTERY_DC", None],
                            },
                            "confidence": {
                                "type": "number",
                                "minimum": 0,
                                "maximum": 1,
                            },
                        },
                    },
                    "qualityIssue": {
                        "type": ["string", "null"],
                        "enum": ["BLURRY", "GLARE", "TOO_DARK", "CUT_OFF", None],
                    },
                },
            },
        },
    }


def build_request(image_path: Path, model: str, max_tokens: int) -> dict[str, Any]:
    media_type = "image/webp" if image_path.suffix.lower() == ".webp" else "image/jpeg"
    encoded = base64.b64encode(image_path.read_bytes()).decode("ascii")
    payload: dict[str, Any] = {
        "model": model,
        "temperature": 0,
        "max_tokens": max_tokens,
        "response_format": response_format(),
        "messages": [
            {"role": "system", "content": FIXED_PROMPT},
            {
                "role": "user",
                "content": [
                    {"type": "text", "text": USER_TEXT},
                    {
                        "type": "image_url",
                        "image_url": {"url": f"data:{media_type};base64,{encoded}"},
                    },
                ],
            },
        ],
    }
    reasoning_effort = os.environ.get("APP_LABEL_SCAN_EXTRACTOR_REASONING_EFFORT", "none").strip()
    if reasoning_effort:
        payload["reasoning_effort"] = reasoning_effort
    zdr = os.environ.get("APP_LABEL_SCAN_EXTRACTOR_ZDR")
    if zdr is not None and zdr != "":
        payload["zdr"] = env_bool("APP_LABEL_SCAN_EXTRACTOR_ZDR", True)
    training = os.environ.get("APP_LABEL_SCAN_EXTRACTOR_TRAINING")
    if training is not None and training != "":
        payload["training"] = env_bool("APP_LABEL_SCAN_EXTRACTOR_TRAINING", False)
    return payload


def extract_json(content: Any) -> dict[str, Any]:
    if isinstance(content, dict):
        return content
    if not isinstance(content, str):
        raise ValueError("response content is not text")
    text = content.strip()
    if text.startswith("```"):
        first_newline = text.find("\n")
        text = text[3:].strip() if first_newline < 0 else text[first_newline + 1 :].strip()
        if text.endswith("```"):
            text = text[:-3].strip()
    try:
        parsed = json.loads(text)
    except json.JSONDecodeError:
        start = text.find("{")
        end = text.rfind("}")
        if start < 0 or end <= start:
            raise ValueError("response content is not valid JSON") from None
        parsed = json.loads(text[start : end + 1])
    if not isinstance(parsed, dict):
        raise ValueError("response content is not a JSON object")
    return parsed


def call_endpoint(
    base_url: str,
    api_key: str,
    payload: dict[str, Any],
    timeout_seconds: float,
    max_attempts: int,
    initial_backoff: float,
) -> tuple[dict[str, Any], float]:
    url = base_url.rstrip("/") + "/chat/completions"
    body = json.dumps(payload).encode("utf-8")
    headers = {
        "Content-Type": "application/json",
        "Accept": "application/json",
        "Authorization": f"Bearer {api_key}",
        "User-Agent": os.environ.get("APP_LABEL_SCAN_EXTRACTOR_USER_AGENT", "workshop-api"),
    }
    session_header = os.environ.get("APP_LABEL_SCAN_EXTRACTOR_SESSION_HEADER_NAME", "").strip()
    session_value = os.environ.get("APP_LABEL_SCAN_EXTRACTOR_SESSION_HEADER_VALUE", "").strip()
    if session_header and session_value:
        headers[session_header] = session_value

    started = time.monotonic()
    deadline = started + timeout_seconds
    last_error: Exception | None = None
    for attempt in range(1, max_attempts + 1):
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            break
        request = urllib.request.Request(url, data=body, headers=headers, method="POST")
        try:
            with urllib.request.urlopen(request, timeout=remaining) as response:
                raw = response.read().decode("utf-8")
            elapsed = time.monotonic() - started
            return json.loads(raw), elapsed
        except urllib.error.HTTPError as error:
            status = error.code
            if status != 429 and status < 500:
                raise RuntimeError(f"non-retryable HTTP status {status}") from None
            last_error = error
            print(f"  transient HTTP {status} (attempt {attempt}/{max_attempts})", file=sys.stderr)
        except (urllib.error.URLError, TimeoutError, OSError) as error:
            last_error = error
            print(f"  transient network error (attempt {attempt}/{max_attempts})", file=sys.stderr)
        if attempt >= max_attempts:
            break
        backoff = initial_backoff * (2 ** (attempt - 1))
        remaining_after = deadline - time.monotonic()
        if remaining_after <= 0 or backoff >= remaining_after:
            break
        time.sleep(backoff)
    raise RuntimeError("label extraction unavailable") from last_error


def normalize(value: Any) -> str:
    if value is None:
        return ""
    text = unicodedata.normalize("NFKD", str(value))
    text = "".join(ch for ch in text if not unicodedata.combining(ch))
    return " ".join(text.lower().split())


def first_value(field: Any) -> Any:
    if isinstance(field, dict):
        value = field.get("value")
    else:
        value = field
    if value is None:
        return None
    value = str(value).strip()
    return value if value else None


def load_ground_truth(path: Path) -> dict[str, Any]:
    if not path.is_file():
        raise ValueError(f"missing ground truth file {path.name}")
    data = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(data, dict):
        raise ValueError(f"{path.name} must hold a JSON object")
    voltage = data.get("voltage")
    if voltage not in VALID_VOLTAGES:
        raise ValueError(f"{path.name}: invalid voltage {voltage!r}")
    quality = data.get("qualityIssue")
    if quality not in VALID_QUALITY_ISSUES:
        raise ValueError(f"{path.name}: invalid qualityIssue {quality!r}")
    return data


def percentile(values: list[float], fraction: float) -> float:
    if not values:
        return 0.0
    ordered = sorted(values)
    index = max(0, min(len(ordered) - 1, int((fraction * len(ordered) + 0.999999) - 1)))
    return ordered[index]


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Benchmark the label extraction endpoint against an annotated local dataset.",
        epilog=(
            "Ground truth: each image <name>.webp/.jpg/.jpeg needs <name>.json with optional keys "
            "brand, model, labelType, serialNumber, voltage (V127|V220|BIVOLT|BATTERY_DC|null) and "
            "qualityIssue (null|BLURRY|GLARE|TOO_DARK|CUT_OFF). Dataset path comes from "
            "LABEL_SCAN_DATASET_DIR (default: label-scan-dataset/ at the repository root)."
        ),
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    return parser.parse_args()


def main() -> int:
    parse_args()
    repo_root = Path(__file__).resolve().parent.parent
    dataset_dir = Path(
        os.environ.get("LABEL_SCAN_DATASET_DIR", str(repo_root / "label-scan-dataset"))
    ).expanduser()
    if not dataset_dir.is_dir():
        print(
            f"dataset directory not found: {dataset_dir} "
            "(set LABEL_SCAN_DATASET_DIR; real photos stay outside git)",
            file=sys.stderr,
        )
        return 2

    base_url = os.environ.get("APP_LABEL_SCAN_EXTRACTOR_BASE_URL", "").strip()
    api_key = os.environ.get("APP_LABEL_SCAN_EXTRACTOR_API_KEY", "").strip()
    model = os.environ.get("APP_LABEL_SCAN_EXTRACTOR_MODEL", "").strip()
    if not base_url or not api_key or not model:
        print(
            "APP_LABEL_SCAN_EXTRACTOR_BASE_URL, APP_LABEL_SCAN_EXTRACTOR_API_KEY and "
            "APP_LABEL_SCAN_EXTRACTOR_MODEL are required",
            file=sys.stderr,
        )
        return 2

    try:
        timeout_seconds = parse_duration_seconds(
            os.environ.get("APP_LABEL_SCAN_EXTRACTOR_TIMEOUT", "PT9S")
        )
        initial_backoff = parse_duration_seconds(
            os.environ.get("APP_LABEL_SCAN_EXTRACTOR_INITIAL_BACKOFF", "PT0.5S")
        )
        max_attempts = int(os.environ.get("APP_LABEL_SCAN_EXTRACTOR_MAX_ATTEMPTS", "3"))
        max_tokens = int(os.environ.get("APP_LABEL_SCAN_EXTRACTOR_MAX_TOKENS", "1200"))
        env_bool("APP_LABEL_SCAN_EXTRACTOR_ZDR", True)
        env_bool("APP_LABEL_SCAN_EXTRACTOR_TRAINING", False)
    except ValueError as error:
        print(str(error), file=sys.stderr)
        return 2

    images = sorted(
        path
        for path in dataset_dir.iterdir()
        if path.is_file() and path.suffix.lower() in IMAGE_SUFFIXES
    )
    if not images:
        print(f"no WebP/JPEG images found in {dataset_dir}", file=sys.stderr)
        return 2

    latencies_ms: list[float] = []
    costs_micros: list[float] = []
    brand_total = brand_exact = 0
    model_total = model_exact = 0
    serial_with_truth = serial_exact = 0
    invented_serials = 0
    failures: list[str] = []

    for image_path in images:
        truth_path = image_path.with_suffix(".json")
        try:
            truth = load_ground_truth(truth_path)
        except (ValueError, json.JSONDecodeError) as error:
            print(str(error), file=sys.stderr)
            return 2
        payload = build_request(image_path, model, max_tokens)
        try:
            response, elapsed = call_endpoint(
                base_url, api_key, payload, timeout_seconds, max_attempts, initial_backoff
            )
            choices = response.get("choices") or []
            if not choices:
                raise ValueError("response has no choices")
            message = choices[0].get("message") or {}
            extracted = extract_json(message.get("content"))
        except Exception as error:  # noqa: BLE001 - manual benchmark reports every failure
            failures.append(f"{image_path.name}: {error}")
            print(f"{image_path.name}: FAIL ({error})", file=sys.stderr)
            continue

        latency_ms = elapsed * 1000
        latencies_ms.append(latency_ms)
        usage = response.get("usage") or {}
        cost_micros = usage.get("cost_micros")
        if cost_micros is None and isinstance(usage.get("cost"), (int, float)):
            cost_micros = round(float(usage["cost"]) * 1_000_000)
        if cost_micros is not None:
            costs_micros.append(float(cost_micros))

        truth_brand = normalize(truth.get("brand"))
        truth_model = normalize(truth.get("model"))
        truth_serial = normalize(truth.get("serialNumber"))
        got_brand = normalize(first_value(extracted.get("brand")))
        got_model = normalize(first_value(extracted.get("model")))
        got_serial = normalize(first_value(extracted.get("serialNumber")))

        brand_total += 1
        brand_exact += int(got_brand == truth_brand)
        model_total += 1
        model_exact += int(got_model == truth_model)
        if truth_serial:
            serial_with_truth += 1
            serial_exact += int(got_serial == truth_serial)
        elif got_serial:
            invented_serials += 1

        line_ok = got_brand == truth_brand and got_model == truth_model
        if truth_serial:
            line_ok = line_ok and got_serial == truth_serial
        if not line_ok:
            failures.append(
                f"{image_path.name}: expected=({truth.get('brand')}, {truth.get('model')}, "
                f"{truth.get('serialNumber')}) got=({first_value(extracted.get('brand'))}, "
                f"{first_value(extracted.get('model'))}, "
                f"{first_value(extracted.get('serialNumber'))})"
            )
        print(
            f"{image_path.name}: brand={first_value(extracted.get('brand'))!r} "
            f"model={first_value(extracted.get('model'))!r} "
            f"serial={first_value(extracted.get('serialNumber'))!r} "
            f"voltage={first_value(extracted.get('voltage'))!r} "
            f"qualityIssue={extracted.get('qualityIssue')!r} "
            f"latency_ms={latency_ms:.0f} cost_micros={cost_micros}"
        )

    brand_rate = brand_exact / brand_total if brand_total else 0.0
    model_rate = model_exact / model_total if model_total else 0.0
    serial_rate = serial_exact / serial_with_truth if serial_with_truth else 1.0
    invented_rate = invented_serials / len(images) if images else 0.0
    p95_ms = percentile(latencies_ms, 0.95)
    p50_ms = statistics.median(latencies_ms) if latencies_ms else 0.0
    total_cost_micros = sum(costs_micros)
    average_cost_micros = (
        total_cost_micros / len(costs_micros) if costs_micros else None
    )

    print()
    print(f"images: {len(images)}")
    print(f"brand exact: {brand_exact}/{brand_total} ({brand_rate:.1%}) gate >= 95%")
    print(f"model exact: {model_exact}/{model_total} ({model_rate:.1%}) gate >= 95%")
    print(
        f"serial exact: {serial_exact}/{serial_with_truth} ({serial_rate:.1%}) "
        "of serial-bearing labels, gate >= 90%"
    )
    print(f"invented serial: {invented_serials}/{len(images)} ({invented_rate:.1%}) gate <= 2%")
    print(f"latency p50/p95: {p50_ms:.0f} ms / {p95_ms:.0f} ms (gate p95 <= 10000 ms)")
    if average_cost_micros is None:
        print("cost: not reported by endpoint")
    else:
        print(
            f"cost: total {total_cost_micros:.0f} micros, "
            f"average {average_cost_micros:.0f} micros/photo"
        )
    if failures:
        print("failures:")
        for failure in failures:
            print(f"  - {failure}")

    gates_ok = (
        not failures
        and brand_rate >= 0.95
        and model_rate >= 0.95
        and serial_rate >= 0.90
        and invented_rate <= 0.02
        and p95_ms <= 10_000
    )
    print("gates: PASS" if gates_ok else "gates: FAIL")
    return 0 if gates_ok else 1


if __name__ == "__main__":
    sys.exit(main())

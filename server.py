import os, json, io
from datetime import datetime, timezone
from pathlib import Path
from typing import Optional

from fastapi import FastAPI, UploadFile, File, Form
from fastapi.middleware.cors import CORSMiddleware
from google import genai
from google.genai import types

app = FastAPI(title="TradeMind local signal service")
# Loopback only. CORS is restricted to local Android app requests.
app.add_middleware(
    CORSMiddleware,
    allow_origins=["http://127.0.0.1", "http://localhost"],
    allow_credentials=False,
    allow_methods=["POST", "GET"],
    allow_headers=["*"],
)

OUT = Path(__file__).parent / "signals"
OUT.mkdir(exist_ok=True)

PROMPT = """
You are TradeMind AI, a cautious chart-reading assistant.
Analyze only visible chart information in this screenshot. This is NOT a verified live data feed.
Do not invent prices, indicators, timestamps, asset labels, or candles. If unclear, choose WAIT.
Do not promise profit. confidence_score is a subjective image-readability/technical-alignment score,
NOT a probability of winning.

Return one JSON object:
{
 "asset":"string",
 "timeframe":"string",
 "signal":"BUY"|"SELL"|"WAIT",
 "confidence_score":0,
 "trend_observation":"string",
 "visible_evidence":["string"],
 "uncertainties":["string"],
 "risk_note":"string",
 "reason":"string"
}
Rules:
- WAIT if screenshot is blurry, cropped, obstructed, stale-looking, or lacks readable candles.
- WAIT if evidence is mixed or chart timeframe/asset is unclear.
- Never advise stake size, martingale, leverage, or guaranteed returns.
- Do not infer ExpertOption OTC quotes from other markets.
- The screenshot may include UI elements; analyze chart only.
"""

def get_client():
    key = os.getenv("GEMINI_API_KEY")
    if not key:
        raise RuntimeError("GEMINI_API_KEY is not set in Termux.")
    return genai.Client(api_key=key)

@app.get("/health")
def health():
    return {"ok": True, "service": "TradeMind local signal service"}

@app.post("/analyze")
async def analyze(
    image: UploadFile = File(...),
    asset: str = Form("Unknown"),
    timeframe: str = Form("Unknown"),
):
    data = await image.read()
    if not data or len(data) > 6_000_000:
        return {"signal":"WAIT","confidence_score":0,"reason":"Image empty or larger than 6 MB.","uncertainties":["Invalid image size."]}
    content_type = image.content_type or "image/png"
    if content_type not in ("image/png","image/jpeg","image/webp"):
        return {"signal":"WAIT","confidence_score":0,"reason":"Unsupported image type.","uncertainties":["Use PNG, JPEG, or WEBP."]}
    try:
        model = os.getenv("GEMINI_MODEL", "gemini-2.5-flash")
        client = get_client()
        response = client.models.generate_content(
            model=model,
            contents=[
                types.Part.from_bytes(data=data, mime_type=content_type),
                f"{PROMPT}\nUser context: asset={asset}; timeframe={timeframe}.",
            ],
            config=types.GenerateContentConfig(
                response_mime_type="application/json",
                temperature=0.1,
            ),
        )
        result = json.loads((response.text or "").strip())
        if result.get("signal") not in ("BUY","SELL","WAIT"):
            raise ValueError("Invalid model signal")
        score = result.get("confidence_score", 0)
        if not isinstance(score, (int,float)) or not 0 <= score <= 100:
            score = 0
        uncertainties = result.get("uncertainties") or []
        if score < 65 or len(uncertainties) >= 3:
            result["signal"] = "WAIT"
        result["confidence_score"] = int(score)
        result["generated_at_utc"] = datetime.now(timezone.utc).isoformat()
        result["source"] = "user-authorized screen frame; not verified live market data"
        result["execution"] = "signal_only_no_trade_execution"
        # Save analysis metadata, not the screenshot.
        with (OUT / "journal.jsonl").open("a", encoding="utf-8") as f:
            f.write(json.dumps(result, ensure_ascii=False) + "\n")
        return result
    except Exception as e:
        return {
            "signal":"WAIT",
            "confidence_score":0,
            "reason":"Analysis unavailable; no directional signal generated.",
            "uncertainties":[str(e)[:240]],
            "execution":"signal_only_no_trade_execution"
        }

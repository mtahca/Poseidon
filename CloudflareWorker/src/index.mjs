/**
 * Poseidon Menteşe — Shared Cloud AI Brief & Smart Alert / APNs Push Worker
 * Designed strictly for Cloudflare Workers Free + KV Free limits:
 *  - 1 single hourly Cron trigger (0 * * * *)
 *  - ~24-35 KV writes/day (free limit: 1,000/day)
 *  - Cached JSON responses (Edge Cache-Control)
 *  - Zero paid add-ons (no Durable Objects, R2, or Queues)
 */

const LAT = 37.2153;
const LON = 28.3636;
const TZ = "Europe/Istanbul";
const GEMINI_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/interactions";
const GEMINI_API_REVISION = "2026-05-20";

const KV_BRIEF_KEY = "mentese:brief:v1";
const KV_ALERTS_KEY = "mentese:alerts:v1";
const KV_DEVICES_KEY = "mentese:devices:v1";
const KV_SENT_LOG_KEY = "mentese:sent:v1";

// MARK: - Istanbul Time Helpers

function istanbulParts(date = new Date()) {
  const fmt = new Intl.DateTimeFormat("en-GB", {
    timeZone: TZ,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
    hour: "2-digit",
    minute: "2-digit",
    weekday: "short",
    hour12: false,
  });
  const map = Object.fromEntries(fmt.formatToParts(date).map((p) => [p.type, p.value]));
  const hour = Number(map.hour === "24" ? "0" : map.hour);
  const minute = Number(map.minute);
  return {
    dateKey: `${map.year}-${map.month}-${map.day}`,
    timeLabel: `${map.year}-${map.month}-${map.day} ${String(hour).padStart(2, "0")}:${String(minute).padStart(2, "0")}`,
    hour,
    minute,
    weekday: map.weekday, // Sun, Mon, ...
  };
}

function turkishDayName(isoDate) {
  const d = new Date(`${isoDate}T12:00:00+03:00`);
  return new Intl.DateTimeFormat("tr-TR", { timeZone: TZ, weekday: "long" }).format(d);
}

// MARK: - Safe JSON Fetch

async function fetchJSON(url, headers = {}, timeoutMs = 8000) {
  const res = await fetch(url, {
    headers: { Accept: "application/json", ...headers },
    signal: AbortSignal.timeout(timeoutMs),
  });
  if (!res.ok) throw new Error(`HTTP ${res.status} for ${url}`);
  return res.json();
}

// MARK: - Multi-Source Weather Aggregation (Poseidon + Open-Meteo + MGM + MET Norway)

async function fetchPoseidon() {
  try {
    const rows = await fetchJSON(`https://nodejs.hcmr.gr/forB/METEO/${LAT}/${LON}`);
    if (!Array.isArray(rows)) return { daily: {}, hourly: [] };
    const dailyAcc = {};
    const hourly = [];
    for (const row of rows) {
      if (!row?.date || typeof row?.data !== "string") continue;
      const fields = row.data.split(",").map((x) => Number(x.trim()));
      if (fields.length !== 7 || fields.some((n, i) => i !== 2 && i !== 3 && !Number.isFinite(n))) continue;
      const [temp, wind, , , snow, rain, pressure] = fields;
      if (temp < -60 || temp > 60 || rain < 0) continue;
      const dt = new Date(row.date);
      const parts = istanbulParts(dt);
      hourly.push({ time: dt.toISOString(), dateKey: parts.dateKey, hour: parts.hour, temp, wind, rain, snow, pressure });
      if (!dailyAcc[parts.dateKey]) {
        dailyAcc[parts.dateKey] = { temps: [], rain: 0, slots: 0 };
      }
      dailyAcc[parts.dateKey].temps.push(temp);
      dailyAcc[parts.dateKey].rain += rain;
      dailyAcc[parts.dateKey].slots += 1;
    }
    const daily = {};
    for (const [k, v] of Object.entries(dailyAcc)) {
      daily[k] = {
        lowC: round1(Math.min(...v.temps)),
        highC: round1(Math.max(...v.temps)),
        rainMM: round1(v.rain),
        slots: v.slots,
      };
    }
    return { daily, hourly };
  } catch {
    return { daily: {}, hourly: [] };
  }
}

async function fetchOpenMeteoRich() {
  try {
    const u = new URL("https://api.open-meteo.com/v1/forecast");
    u.searchParams.set("latitude", String(LAT));
    u.searchParams.set("longitude", String(LON));
    u.searchParams.set("hourly", "temperature_2m,apparent_temperature,precipitation,precipitation_probability,wind_speed_10m,wind_gusts_10m,weather_code");
    u.searchParams.set("daily", "temperature_2m_min,temperature_2m_max,precipitation_sum,precipitation_probability_max,weather_code");
    u.searchParams.set("wind_speed_unit", "ms");
    u.searchParams.set("forecast_days", "7");
    u.searchParams.set("timezone", TZ);
    return await fetchJSON(u.toString());
  } catch {
    return null;
  }
}

async function fetchOpenMeteoModel(modelKey) {
  try {
    const u = new URL("https://api.open-meteo.com/v1/forecast");
    u.searchParams.set("latitude", String(LAT));
    u.searchParams.set("longitude", String(LON));
    u.searchParams.set("models", modelKey);
    u.searchParams.set("daily", "temperature_2m_min,temperature_2m_max,precipitation_sum");
    u.searchParams.set("forecast_days", "7");
    u.searchParams.set("timezone", TZ);
    const data = await fetchJSON(u.toString());
    const d = data?.daily;
    if (!d?.time) return {};
    const out = {};
    for (let i = 0; i < d.time.length; i++) {
      const lo = d.temperature_2m_min?.[i];
      const hi = d.temperature_2m_max?.[i];
      if (typeof lo !== "number" || typeof hi !== "number") continue;
      out[d.time[i]] = {
        lowC: round1(lo),
        highC: round1(hi),
        rainMM: round1(Math.max(0, d.precipitation_sum?.[i] ?? 0)),
      };
    }
    return out;
  } catch {
    return {};
  }
}

async function fetchMGM() {
  const headers = {
    Origin: "https://www.mgm.gov.tr",
    Referer: "https://www.mgm.gov.tr/",
    "User-Agent": "Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X)",
  };
  try {
    let merkezId = 94801;
    let istNo = 17292;
    try {
      const centers = await fetchJSON("https://servis.mgm.gov.tr/web/merkezler?il=Mugla", headers, 6000);
      const target = (centers || []).find((c) => /menteşe|merkez/i.test(c?.ilce || "")) || centers?.[0];
      if (target?.merkezId) merkezId = target.merkezId;
      if (target?.gunlukTahminIstNo) istNo = target.gunlukTahminIstNo;
    } catch {
      // use fallback IDs
    }

    const [liveArr, dailyArr] = await Promise.all([
      fetchJSON(`https://servis.mgm.gov.tr/web/sondurumlar?merkezid=${merkezId}`, headers, 6000).catch(() => []),
      fetchJSON(`https://servis.mgm.gov.tr/web/tahminler/gunluk?istno=${istNo}`, headers, 6000).catch(() => []),
    ]);

    let station = null;
    const s = liveArr?.[0];
    if (s && typeof s.sicaklik === "number" && s.sicaklik > -50 && s.sicaklik < 60) {
      station = {
        name: "MGM Menteşe İstasyonu",
        observedLocal: s.veriZamani ? istanbulParts(new Date(s.veriZamani)).timeLabel : istanbulParts().timeLabel,
        temperatureC: round1(s.sicaklik),
        humidityPercent: validNum(s.nem, 0, 100) ? Math.round(s.nem) : null,
        pressureHPa: validNum(s.denizeIndirgenmisBasinc, 850, 1100)
          ? round1(s.denizeIndirgenmisBasinc)
          : validNum(s.aktuelBasinc, 850, 1100) ? round1(s.aktuelBasinc) : null,
        windMS: validNum(s.ruzgarHiz, 0, 250) ? round1(s.ruzgarHiz / 3.6) : null,
        rainTodayMM: validNum(s.yagis00Now, 0, 500) ? round1(s.yagis00Now) : null,
      };
    }

    const daily = {};
    const g = dailyArr?.[0];
    if (g) {
      for (let i = 1; i <= 5; i++) {
        const dtStr = g[`tarihGun${i}`];
        const lo = g[`enDusukGun${i}`];
        const hi = g[`enYuksekGun${i}`];
        const code = g[`hadiseGun${i}`];
        if (!dtStr || !validNum(lo, -50, 60) || !validNum(hi, -50, 60)) continue;
        const key = istanbulParts(new Date(dtStr)).dateKey;
        daily[key] = { lowC: round1(lo), highC: round1(hi), code: code || "" };
      }
    }
    return { station, daily };
  } catch {
    return { station: null, daily: {} };
  }
}

async function fetchMetNorway() {
  try {
    const data = await fetchJSON(
      `https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=${LAT}&lon=${LON}`,
      { "User-Agent": "PoseidonMenteseWorker/1.0 (dev.mugla.poseidon)" },
      7000
    );
    const series = data?.properties?.timeseries || [];
    const byDay = {};
    for (const item of series) {
      const temp = item?.data?.instant?.details?.air_temperature;
      if (typeof temp !== "number") continue;
      const key = istanbulParts(new Date(item.time)).dateKey;
      const r1 = item?.data?.next_1_hours?.details?.precipitation_amount;
      const r6 = item?.data?.next_6_hours?.details?.precipitation_amount;
      const rain = typeof r1 === "number" ? r1 : typeof r6 === "number" ? r6 / 6 : 0;
      if (!byDay[key]) byDay[key] = { temps: [], rain: 0 };
      byDay[key].temps.push(temp);
      byDay[key].rain += Math.max(0, rain);
    }
    const daily = {};
    for (const [k, v] of Object.entries(byDay)) {
      if (v.temps.length < 3) continue;
      daily[k] = { lowC: round1(Math.min(...v.temps)), highC: round1(Math.max(...v.temps)), rainMM: round1(v.rain) };
    }
    return daily;
  } catch {
    return {};
  }
}

async function fetchAppleWeatherKit(env) {
  const jwt = await createWeatherKitJwt(env);
  if (!jwt) return { daily: {}, alerts: [] };
  try {
    const u = new URL(`https://weatherkit.apple.com/api/v1/weather/tr/${LAT}/${LON}`);
    u.searchParams.set("dataSets", "forecastDaily,weatherAlerts");
    u.searchParams.set("timezone", TZ);
    u.searchParams.set("countryCode", "TR");
    const data = await fetchJSON(u.toString(), { Authorization: `Bearer ${jwt}` }, 8000);
    const daily = {};
    for (const d of data?.forecastDaily?.days || []) {
      if (!d?.forecastStart || typeof d.temperatureMin !== "number" || typeof d.temperatureMax !== "number") continue;
      const key = istanbulParts(new Date(d.forecastStart)).dateKey;
      daily[key] = {
        lowC: round1(d.temperatureMin),
        highC: round1(d.temperatureMax),
        rainMM: typeof d.precipitationAmount === "number" ? round1(Math.max(0, d.precipitationAmount)) : 0,
        precipChance: typeof d.precipitationChance === "number" ? Math.round(d.precipitationChance * 100) : null,
        code: d.conditionCode || "",
      };
    }
    const alerts = [];
    for (const a of data?.weatherAlerts?.alerts || []) {
      if (!a?.id || !a?.description) continue;
      const sev = (a.severity || "").toLowerCase();
      alerts.push({
        id: `apple_alert:${a.id}`,
        kind: "rainAlert",
        severity: sev === "extreme" || sev === "severe" ? "high" : "medium",
        title: `Resmi Hava Uyarısı · ${a.source || "Apple Weather"}`,
        body: a.description,
        createdAt: a.effectiveTime || new Date().toISOString(),
      });
    }
    return { daily, alerts };
  } catch (err) {
    console.log(JSON.stringify({ event: "weatherkit_error", message: String(err) }));
    return { daily: {}, alerts: [] };
  }
}

async function gatherMenteseSnapshot(env) {
  const now = new Date();
  const nowParts = istanbulParts(now);

  const [poseidon, omRich, ecmwf, icon, gfs, arpege, mgm, metNo, appleWK] = await Promise.all([
    fetchPoseidon(),
    fetchOpenMeteoRich(),
    fetchOpenMeteoModel("ecmwf_ifs025"),
    fetchOpenMeteoModel("icon_seamless"),
    fetchOpenMeteoModel("gfs_seamless"),
    fetchOpenMeteoModel("meteofrance_seamless"),
    fetchMGM(),
    fetchMetNorway(),
    fetchAppleWeatherKit(env),
  ]);

  const weights = {
    ECMWF: 1.35,
    Poseidon: 1.30,
    "Apple Weather": 1.25,
    ICON: 1.15,
    MGM: 1.15,
    "MET No": 1.05,
    ARPEGE: 1.00,
    GFS: 0.90,
  };

  const modelMaps = {
    Poseidon: poseidon.daily,
    ECMWF: ecmwf,
    "Apple Weather": appleWK.daily,
    ICON: icon,
    MGM: mgm.daily,
    "MET No": metNo,
    ARPEGE: arpege,
    GFS: gfs,
  };

  const activeSources = Object.entries(modelMaps)
    .filter(([, m]) => Object.keys(m).length > 0)
    .map(([name]) => name);

  const dateKeys = (omRich?.daily?.time || Object.keys(poseidon.daily).sort()).slice(0, 7);
  const days = [];

  for (let i = 0; i < dateKeys.length; i++) {
    const key = dateKeys[i];
    const allModels = {};
    let loNum = 0, loDen = 0, hiNum = 0, hiDen = 0, rainNum = 0, rainDen = 0;
    const highs = [];
    const lows = [];
    let wetVotes = 0, rainVotes = 0;

    for (const [name, map] of Object.entries(modelMaps)) {
      const m = map[key];
      if (!m) continue;
      const w = name === "Poseidon" && (m.slots ?? 8) < 7 ? weights[name] * 0.35 : weights[name];
      loNum += m.lowC * w;
      loDen += w;
      hiNum += m.highC * w;
      hiDen += w;
      lows.push(m.lowC);
      highs.push(m.highC);
      if (typeof m.rainMM === "number") {
        rainNum += m.rainMM * w;
        rainDen += w;
        rainVotes += w;
        if (m.rainMM >= 0.3) wetVotes += w;
      }
      allModels[name] = {
        lowC: m.lowC,
        highC: m.highC,
        precipitation: typeof m.rainMM === "number" ? `${m.rainMM} mm` : (m.code || "—"),
        precipitationMM: typeof m.rainMM === "number" ? m.rainMM : null,
      };
    }

    const omLo = omRich?.daily?.temperature_2m_min?.[i];
    const omHi = omRich?.daily?.temperature_2m_max?.[i];
    const omRain = omRich?.daily?.precipitation_sum?.[i] ?? 0;
    const omProb = omRich?.daily?.precipitation_probability_max?.[i] ?? (omRain >= 0.3 ? 60 : 5);
    const wmo = omRich?.daily?.weather_code?.[i] ?? 2;

    const lowC = round1(loDen > 0 ? loNum / loDen : (omLo ?? 10));
    const highC = round1(Math.max(lowC, hiDen > 0 ? hiNum / hiDen : (omHi ?? 15)));
    const rainMM = round1(rainDen > 0 ? rainNum / rainDen : omRain);
    const voteProb = rainVotes > 0 ? Math.round((wetVotes / rainVotes) * 100) : omProb;
    const precipProbability = Math.min(100, Math.max(0, Math.round(voteProb * 0.55 + omProb * 0.45)));
    const spread = lows.length >= 2
      ? round1(((Math.max(...lows) - Math.min(...lows)) + (Math.max(...highs) - Math.min(...highs))) / 2)
      : 1.0;
    const confidence = spread <= 2.2 ? "Yüksek" : spread <= 4.0 ? "Orta" : "Düşük";

    days.push({
      dateKey: key,
      date: `${key} ${turkishDayName(key)}`,
      poseidonSlots: poseidon.daily[key]?.slots ?? 0,
      consensus: {
        lowC,
        highC,
        rainMM,
        precipProbability,
        condition: wmoTurkish(wmo),
        confidence,
        tempSpreadC: spread,
      },
      allModels,
    });
  }

  // Extract next 24 hours from Open-Meteo rich hourly
  const next24h = [];
  const omH = omRich?.hourly;
  if (omH?.time) {
    const nowIsoPrefix = `${nowParts.dateKey}T${String(nowParts.hour).padStart(2, "0")}`;
    let startIdx = omH.time.findIndex((t) => t >= nowIsoPrefix);
    if (startIdx < 0) startIdx = 0;
    for (let i = startIdx; i < Math.min(omH.time.length, startIdx + 24); i++) {
      next24h.push({
        hour: omH.time[i].slice(11, 16),
        dateKey: omH.time[i].slice(0, 10),
        temperatureC: round1(omH.temperature_2m?.[i] ?? 12),
        rainMM: round1(Math.max(0, omH.precipitation?.[i] ?? 0)),
        precipProbability: omH.precipitation_probability?.[i] ?? 0,
        windMS: round1(omH.wind_speed_10m?.[i] ?? 0),
        gustMS: round1(omH.wind_gusts_10m?.[i] ?? 0),
      });
    }
  }

  return {
    asOfLocal: nowParts.timeLabel,
    dateKey: nowParts.dateKey,
    hour: nowParts.hour,
    weekday: nowParts.weekday,
    activeSources,
    liveStation: mgm.station,
    days,
    next24h,
    officialAlerts: appleWK.alerts,
  };
}

// MARK: - Smart Event Alert Detector

function detectWeatherEvents(snapshot) {
  const events = Array.isArray(snapshot.officialAlerts) ? [...snapshot.officialAlerts] : [];
  const today = snapshot.days[0];
  const tomorrow = snapshot.days[1];
  const next24h = snapshot.next24h || [];

  // 1. Approaching rain in next 1-2 hours (when current hour is dry)
  const currentRain = next24h[0]?.rainMM ?? 0;
  const upcomingRain = next24h.slice(1, 3).find((h) => h.rainMM >= 0.6 || h.precipProbability >= 65);
  if (currentRain < 0.2 && upcomingRain) {
    events.push({
      id: `rain_soon:${snapshot.dateKey}:${upcomingRain.hour.slice(0, 2)}`,
      kind: "rainAlert",
      severity: upcomingRain.rainMM >= 3.0 ? "high" : "medium",
      title: "Menteşe’de yağış yaklaşıyor",
      body: `${upcomingRain.hour} civarında yağış bekleniyor (${upcomingRain.rainMM > 0 ? `${upcomingRain.rainMM} mm · ` : ""}%${upcomingRain.precipProbability} olasılık).`,
      createdAt: new Date().toISOString(),
    });
  }

  // 2. Heavy daily rain
  if (today && today.consensus.rainMM >= 15) {
    events.push({
      id: `heavy_rain:${snapshot.dateKey}`,
      kind: "rainAlert",
      severity: "high",
      title: "Kuvvetli yağış uyarısı",
      body: `Bugün Menteşe için ortalama ${today.consensus.rainMM} mm yağış öngörülüyor (%${today.consensus.precipProbability} olasılık).`,
      createdAt: new Date().toISOString(),
    });
  }

  // 3. Frost / cold night alert (send in late afternoon/evening or early morning)
  const targetColdDay = snapshot.hour >= 15 && tomorrow ? tomorrow : today;
  if (targetColdDay && targetColdDay.consensus.lowC <= 2.0) {
    events.push({
      id: `frost_cold:${targetColdDay.dateKey}`,
      kind: "coldAlert",
      severity: targetColdDay.consensus.lowC <= 0 ? "high" : "medium",
      title: "Gece ayazı ve kırağı uyarısı",
      body: `Menteşe’de gece en düşük sıcaklığın ${Math.round(targetColdDay.consensus.lowC)} °C’ye inmesi bekleniyor.`,
      createdAt: new Date().toISOString(),
    });
  }

  // 4. Strong wind gusts in next 12h
  const maxGustSlot = next24h.slice(0, 12).reduce((best, h) => (h.gustMS > (best?.gustMS ?? 0) ? h : best), null);
  if (maxGustSlot && maxGustSlot.gustMS >= 14.0) {
    events.push({
      id: `strong_wind:${snapshot.dateKey}`,
      kind: "windAlert",
      severity: maxGustSlot.gustMS >= 18 ? "high" : "medium",
      title: "Kuvvetli rüzgâr uyarısı",
      body: `${maxGustSlot.hour} civarında rüzgâr hamlelerinin ${maxGustSlot.gustMS} m/s (~${Math.round(maxGustSlot.gustMS * 3.6)} km/sa) seviyesine çıkması bekleniyor.`,
      createdAt: new Date().toISOString(),
    });
  }

  // 5. Sharp temperature drop tomorrow (>= 5°C cooler)
  if (today && tomorrow && today.consensus.highC - tomorrow.consensus.highC >= 5.0 && snapshot.hour >= 14) {
    const drop = Math.round(today.consensus.highC - tomorrow.consensus.highC);
    events.push({
      id: `sharp_drop:${tomorrow.dateKey}`,
      kind: "coldAlert",
      severity: "medium",
      title: "Yarın belirgin soğuma var",
      body: `Menteşe’de yarın en yüksek sıcaklık bugüne göre yaklaşık ${drop} °C düşerek ${Math.round(tomorrow.consensus.highC)} °C civarında olacak.`,
      createdAt: new Date().toISOString(),
    });
  }

  return events;
}

// MARK: - Gemini Interactions API Synthesis (+ Deterministic Fallback)

async function synthesizeWithGemini(snapshot, env) {
  const apiKey = env.GEMINI_API_KEY;
  if (!apiKey) {
    return deterministicFallback(snapshot);
  }
  const model = env.GEMINI_MODEL || "gemini-3.8-flash";

  const instruction = `Menteşe (Muğla, ~650 m rakımlı karstik çukur havza) için çoklu meteoroloji modeli (Poseidon, ECMWF, ICON, MGM, MET Norway, ARPEGE, GFS) ve varsa MGM canlı istasyon ölçümünü sentezleyerek Türkçe uzman değerlendirmesi yaz.
Tüm saatler TSİ, sıcaklıklar °C. Veride olmayan değer veya saat uydurma.
- headline: Ana ekranda görünecek tek cümlelik (en fazla 105 karakter) net bugünün özeti.
- daily: Bugün kalan saatlerde sıcaklık, yağış ve rüzgârı 2–3 kısa cümlede özetle.
- weekly: Önümüzdeki 7 günün sıcaklık ve yağış eğilimini 2–4 cümlede özetle.
- comparison: Modellerin uzlaştığı ve ayrıştığı noktaları kaynak adı ve değerle 2–3 cümlede açıkla.
- alerts: Dikkat gerektiren durumlar (kırağı, sağanak, ani soğuma, kuvvetli rüzgâr); yoksa boş dizi [].
- confidenceNote: Güven düzeyini ve nedenini tek kısa cümlede belirt.
- dailyPush: Sabah push bildirimi için 1–2 cümlelik (en fazla 170 karakter) özet.
- weeklyPush: Haftalık push bildirimi için 2 cümlelik (en fazla 200 karakter) özet.`;

  const compactInput = {
    asOfLocal: snapshot.asOfLocal,
    sources: snapshot.activeSources,
    liveStation: snapshot.liveStation,
    days: snapshot.days,
    next12h: snapshot.next24h.slice(0, 12),
  };

  const payload = {
    model,
    system_instruction: instruction,
    input: JSON.stringify(compactInput),
    generation_config: {
      thinking_level: "minimal",
    },
    response_format: {
      type: "text",
      mime_type: "application/json",
      schema: {
        type: "object",
        properties: {
          headline: { type: "string" },
          daily: { type: "string" },
          weekly: { type: "string" },
          comparison: { type: "string" },
          alerts: { type: "array", items: { type: "string" } },
          confidenceNote: { type: "string" },
          dailyPush: { type: "string" },
          weeklyPush: { type: "string" },
        },
        required: ["headline", "daily", "weekly", "comparison", "alerts", "confidenceNote", "dailyPush", "weeklyPush"],
      },
    },
  };

  let res;
  try {
    res = await fetch(GEMINI_ENDPOINT, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        "Api-Revision": GEMINI_API_REVISION,
        "x-goog-api-key": apiKey,
      },
      body: JSON.stringify(payload),
      signal: AbortSignal.timeout(20000),
    });
  } catch (err) {
    console.log(JSON.stringify({ event: "gemini_fetch_exception", message: String(err) }));
    return deterministicFallback(snapshot);
  }

  if (!res.ok) {
    console.log(JSON.stringify({ event: "gemini_error", status: res.status }));
    return deterministicFallback(snapshot);
  }

  const envelope = await res.json();
  let text = "";
  for (const step of envelope?.steps || []) {
    if (step?.type === "model_output") {
      for (const item of step?.content || []) {
        if (item?.type === "text" && item?.text) text += item.text;
      }
    }
  }
  if (!text) {
    for (const item of envelope?.outputs || []) {
      if (item?.type === "text" && item?.text) text += item.text;
    }
  }

  try {
    const parsed = JSON.parse(text.trim());
    return {
      headline: parsed.headline,
      daily: parsed.daily,
      weekly: parsed.weekly,
      comparison: parsed.comparison,
      alerts: Array.isArray(parsed.alerts) ? parsed.alerts : [],
      confidenceNote: parsed.confidenceNote,
      dailyPush: parsed.dailyPush || parsed.headline,
      weeklyPush: parsed.weeklyPush || parsed.weekly,
      providerLabel: `Bulut · ${friendlyModelName(model)}`,
    };
  } catch {
    return deterministicFallback(snapshot);
  }
}

function deterministicFallback(snapshot) {
  const today = snapshot.days[0];
  const tc = today?.consensus;
  const lo = tc ? Math.round(tc.lowC) : 10;
  const hi = tc ? Math.round(tc.highC) : 15;
  const headline = tc
    ? (tc.precipProbability >= 45 || tc.rainMM >= 0.8
        ? `Bugün Menteşe’de yağış olasılığı %${tc.precipProbability} (${tc.rainMM} mm); sıcaklık ${lo}°–${hi}°.`
        : `Bugün hava ${tc.condition} ve yağışsız; sıcaklık ${lo}° ile ${hi}° arasında.`)
    : "Menteşe çoklu kaynak tahmini güncellendi.";
  const wetDays = snapshot.days.filter((d) => d.consensus.precipProbability >= 45 || d.consensus.rainMM >= 1);
  const weekly = wetDays.length > 0
    ? `Önümüzdeki 7 günde ${wetDays.slice(0, 3).map((d) => d.date.split(" ")[1]).join(", ")} yağış açısından öne çıkıyor.`
    : "Önümüzdeki 7 günde Menteşe’de genel olarak kuru ve sakin bir hava hakim.";
  const comparison = `${snapshot.activeSources.join(", ")} kaynakları ağırlıklı konsensüsle birleştirildi (yayılım ±${tc?.tempSpreadC ?? 1} °C).`;
  return {
    headline,
    daily: headline,
    weekly,
    comparison,
    alerts: [],
    confidenceNote: `${snapshot.activeSources.length} kaynakta ${(tc?.confidence || "Orta").toLowerCase()} uyum.`,
    dailyPush: headline,
    weeklyPush: weekly,
    providerLabel: "Bulut · Konsensüs",
  };
}

// MARK: - Apple APNs & WeatherKit ES256 JWT (WebCrypto)

function hasValidAppleKey(env) {
  const keyId = (env.APNS_KEY_ID || "").trim();
  const teamId = (env.APNS_TEAM_ID || "").trim();
  const pem = env.APNS_PRIVATE_KEY || "";
  return /^[A-Z0-9]{10}$/i.test(keyId) && teamId.length >= 8 && pem.includes("BEGIN PRIVATE KEY");
}

async function importApplePrivateKey(pem) {
  const cleanPem = pem
    .replace(/\\n/g, "\n")
    .replace("-----BEGIN PRIVATE KEY-----", "")
    .replace("-----END PRIVATE KEY-----", "")
    .replace(/\s+/g, "");
  const der = Uint8Array.from(atob(cleanPem), (c) => c.charCodeAt(0));
  return crypto.subtle.importKey(
    "pkcs8",
    der.buffer,
    { name: "ECDSA", namedCurve: "P-256" },
    false,
    ["sign"]
  );
}

async function createApnsJwt(env) {
  if (!hasValidAppleKey(env)) return null;
  try {
    const cryptoKey = await importApplePrivateKey(env.APNS_PRIVATE_KEY);
    const header = base64UrlEncode(JSON.stringify({ alg: "ES256", kid: env.APNS_KEY_ID.trim() }));
    const payload = base64UrlEncode(JSON.stringify({ iss: env.APNS_TEAM_ID.trim(), iat: Math.floor(Date.now() / 1000) }));
    const input = new TextEncoder().encode(`${header}.${payload}`);
    const sigBuffer = await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, cryptoKey, input);
    return `${header}.${payload}.${base64UrlEncodeBytes(new Uint8Array(sigBuffer))}`;
  } catch {
    return null;
  }
}

async function createWeatherKitJwt(env) {
  if (!hasValidAppleKey(env)) return null;
  try {
    const teamId = env.APNS_TEAM_ID.trim();
    const keyId = env.APNS_KEY_ID.trim();
    const bundleId = (env.APNS_BUNDLE_ID || "dev.mugla.poseidon").trim();
    const now = Math.floor(Date.now() / 1000);
    const cryptoKey = await importApplePrivateKey(env.APNS_PRIVATE_KEY);
    const header = base64UrlEncode(JSON.stringify({ alg: "ES256", kid: keyId, id: `${teamId}.${bundleId}` }));
    const payload = base64UrlEncode(JSON.stringify({ iss: teamId, iat: now, exp: now + 3600, sub: bundleId }));
    const input = new TextEncoder().encode(`${header}.${payload}`);
    const sigBuffer = await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, cryptoKey, input);
    return `${header}.${payload}.${base64UrlEncodeBytes(new Uint8Array(sigBuffer))}`;
  } catch {
    return null;
  }
}

async function sendApnsPush(device, title, body, category, env, jwt) {
  const host = device.isSandbox ? "https://api.sandbox.push.apple.com" : "https://api.push.apple.com";
  const topic = env.APNS_BUNDLE_ID || "dev.mugla.poseidon";
  const res = await fetch(`${host}/3/device/${device.token}`, {
    method: "POST",
    headers: {
      authorization: `bearer ${jwt}`,
      "apns-topic": topic,
      "apns-push-type": "alert",
      "apns-priority": "10",
      "content-type": "application/json",
    },
    body: JSON.stringify({
      aps: {
        alert: { title, body },
        sound: "default",
      },
      category,
    }),
    signal: AbortSignal.timeout(6000),
  });
  const detail = res.ok ? null : (await res.text().catch(() => "")).slice(0, 200);
  return { ok: res.ok, status: res.status, detail };
}

async function dispatchNotifications(snapshot, brief, events, env) {
  const jwt = await createApnsJwt(env);
  if (!jwt) return { pushed: 0, reason: "apns_not_configured" };

  const devicesRaw = await env.POSEIDON_KV.get(KV_DEVICES_KEY, "json");
  const devices = Array.isArray(devicesRaw) ? devicesRaw : [];
  if (devices.length === 0) return { pushed: 0, reason: "no_devices" };

  const sentLog = (await env.POSEIDON_KV.get(KV_SENT_LOG_KEY, "json")) || {};
  const jobs = [];

  // Scheduled Daily Summary at 09:00 TSİ
  const dailyKey = `daily:${snapshot.dateKey}`;
  if (snapshot.hour === 9 && !sentLog[dailyKey]) {
    jobs.push({
      id: dailyKey,
      prefKey: "dailySummary",
      title: "Menteşe · Günlük Hava Özeti",
      body: brief.dailyPush || brief.headline,
      bypassQuiet: false,
    });
  }

  // Scheduled Weekly Summary on Sunday 20:00 TSİ
  const weeklyKey = `weekly:${snapshot.dateKey}`;
  if (snapshot.weekday === "Sun" && snapshot.hour === 20 && !sentLog[weeklyKey]) {
    jobs.push({
      id: weeklyKey,
      prefKey: "weeklySummary",
      title: "Menteşe · Haftalık Hava Özeti",
      body: brief.weeklyPush || brief.weekly,
      bypassQuiet: false,
    });
  }

  // Event-driven alerts
  for (const ev of events) {
    if (!sentLog[ev.id]) {
      jobs.push({
        id: ev.id,
        prefKey: ev.kind,
        title: ev.title,
        body: ev.body,
        bypassQuiet: ev.severity === "high",
      });
    }
  }

  if (jobs.length === 0) return { pushed: 0, reason: "nothing_due" };

  const isQuietHour = snapshot.hour >= 23 || snapshot.hour < 7;
  let pushed = 0;
  const invalidTokens = new Set();

  for (const job of jobs) {
    for (const dev of devices) {
      if (dev.prefs?.[job.prefKey] === false) continue;
      if (isQuietHour && dev.prefs?.quietHours !== false && !job.bypassQuiet) continue;
      const result = await sendApnsPush(dev, job.title, job.body, job.prefKey, env, jwt);
      if (result.ok) {
        pushed += 1;
      } else if (result.status === 410 || result.status === 400) {
        invalidTokens.add(dev.token);
      }
    }
    sentLog[job.id] = new Date().toISOString();
  }

  // Prune sent log to last 40 entries to keep KV tiny
  const entries = Object.entries(sentLog).slice(-40);
  await env.POSEIDON_KV.put(KV_SENT_LOG_KEY, JSON.stringify(Object.fromEntries(entries)));

  if (invalidTokens.size > 0) {
    const kept = devices.filter((d) => !invalidTokens.has(d.token));
    await env.POSEIDON_KV.put(KV_DEVICES_KEY, JSON.stringify(kept));
  }

  return { pushed, jobs: jobs.map((j) => j.id) };
}

// MARK: - Full Refresh Pipeline

async function runPipeline(env, forceAI = false) {
  const snapshot = await gatherMenteseSnapshot(env);
  const events = detectWeatherEvents(snapshot);

  const existingBrief = await env.POSEIDON_KV.get(KV_BRIEF_KEY, "json");
  const isThreeHourSlot = snapshot.hour % 3 === 0;
  const stale = !existingBrief?.generatedAt || (Date.now() - Date.parse(existingBrief.generatedAt)) > 3.2 * 3600 * 1000;

  let briefRecord = existingBrief;
  if (forceAI || !existingBrief || isThreeHourSlot || stale) {
    const aiText = await synthesizeWithGemini(snapshot, env);
    briefRecord = {
      generatedAt: new Date().toISOString(),
      asOfLocal: snapshot.asOfLocal,
      sources: snapshot.activeSources,
      liveStation: snapshot.liveStation,
      days: snapshot.days,
      text: aiText,
    };
    await env.POSEIDON_KV.put(KV_BRIEF_KEY, JSON.stringify(briefRecord));
  }

  const alertFeed = {
    updatedAt: new Date().toISOString(),
    asOfLocal: snapshot.asOfLocal,
    dailySummary: briefRecord?.text?.dailyPush || briefRecord?.text?.headline || "",
    weeklySummary: briefRecord?.text?.weeklyPush || briefRecord?.text?.weekly || "",
    events,
  };
  await env.POSEIDON_KV.put(KV_ALERTS_KEY, JSON.stringify(alertFeed));

  const pushReport = await dispatchNotifications(snapshot, briefRecord.text, events, env);
  console.log(JSON.stringify({
    event: "pipeline_complete",
    asOfLocal: snapshot.asOfLocal,
    sources: snapshot.activeSources.length,
    refreshedAI: forceAI || !existingBrief || isThreeHourSlot || stale,
    events: events.length,
    pushReport,
  }));
  return { brief: briefRecord, alerts: alertFeed, pushReport };
}

// MARK: - Worker Entrypoint

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    const path = url.pathname;

    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: corsHeaders() });
    }

    if (request.method === "GET" && (path === "/" || path === "/health")) {
      const [brief, devices] = await Promise.all([
        env.POSEIDON_KV.get(KV_BRIEF_KEY, "json"),
        env.POSEIDON_KV.get(KV_DEVICES_KEY, "json"),
      ]);
      return jsonResponse({
        service: "poseidon-mentese",
        ok: true,
        hasBrief: Boolean(brief),
        lastUpdated: brief?.generatedAt || null,
        provider: brief?.text?.providerLabel || null,
        geminiConfigured: Boolean(env.GEMINI_API_KEY),
        apnsConfigured: hasValidAppleKey(env),
        weatherKitConfigured: hasValidAppleKey(env),
        registeredDevices: Array.isArray(devices) ? devices.length : 0,
      }, 200, "no-store");
    }

    if (request.method === "GET" && path === "/mentese/brief.json") {
      let brief = await env.POSEIDON_KV.get(KV_BRIEF_KEY, "json");
      if (!brief) {
        const fresh = await runPipeline(env, true);
        brief = fresh.brief;
      }
      return jsonResponse(brief, 200, "public, max-age=300");
    }

    if (request.method === "GET" && path === "/mentese/alerts.json") {
      let alerts = await env.POSEIDON_KV.get(KV_ALERTS_KEY, "json");
      if (!alerts) {
        const fresh = await runPipeline(env, false);
        alerts = fresh.alerts;
      }
      return jsonResponse(alerts, 200, "public, max-age=180");
    }

    if (request.method === "POST" && path === "/devices/register") {
      let body;
      try {
        body = await request.json();
      } catch {
        return jsonResponse({ error: "invalid_json" }, 400);
      }
      const token = typeof body?.token === "string" ? body.token.trim().toLowerCase() : "";
      if (!/^[0-9a-f]{64,200}$/.test(token)) {
        return jsonResponse({ error: "invalid_device_token" }, 400);
      }
      const prefs = {
        dailySummary: body?.prefs?.dailySummary !== false,
        weeklySummary: body?.prefs?.weeklySummary !== false,
        rainAlert: body?.prefs?.rainAlert !== false,
        coldAlert: body?.prefs?.coldAlert !== false,
        windAlert: body?.prefs?.windAlert !== false,
        quietHours: body?.prefs?.quietHours !== false,
      };
      const isSandbox = Boolean(body?.isSandbox);
      const existing = (await env.POSEIDON_KV.get(KV_DEVICES_KEY, "json")) || [];
      const filtered = Array.isArray(existing) ? existing.filter((d) => d.token !== token) : [];
      if (filtered.length >= 500) {
        return jsonResponse({ error: "device_limit_reached" }, 429);
      }
      filtered.push({ token, isSandbox, prefs, updatedAt: new Date().toISOString() });
      await env.POSEIDON_KV.put(KV_DEVICES_KEY, JSON.stringify(filtered));
      return jsonResponse({ ok: true, registered: true });
    }

    if (request.method === "DELETE" && path === "/devices/unregister") {
      let body;
      try {
        body = await request.json();
      } catch {
        return jsonResponse({ error: "invalid_json" }, 400);
      }
      const token = typeof body?.token === "string" ? body.token.trim().toLowerCase() : "";
      if (!token) return jsonResponse({ error: "missing_token" }, 400);
      const existing = (await env.POSEIDON_KV.get(KV_DEVICES_KEY, "json")) || [];
      const kept = Array.isArray(existing) ? existing.filter((d) => d.token !== token) : [];
      await env.POSEIDON_KV.put(KV_DEVICES_KEY, JSON.stringify(kept));
      return jsonResponse({ ok: true, unregistered: true });
    }

    if (request.method === "POST" && path === "/admin/refresh") {
      if (!env.ADMIN_TOKEN) {
        return jsonResponse({ error: "admin_token_not_configured" }, 403);
      }
      const auth = request.headers.get("authorization") || "";
      const provided = auth.startsWith("Bearer ") ? auth.slice(7) : "";
      const valid = await constantTimeEqual(provided, env.ADMIN_TOKEN);
      if (!valid) return jsonResponse({ error: "unauthorized" }, 401);
      const res = await runPipeline(env, true);
      return jsonResponse({ ok: true, provider: res.brief?.text?.providerLabel, asOfLocal: res.brief?.asOfLocal, events: res.alerts?.events?.length ?? 0 });
    }

    if (request.method === "POST" && path === "/admin/test-push") {
      if (!env.ADMIN_TOKEN) {
        return jsonResponse({ error: "admin_token_not_configured" }, 403);
      }
      const auth = request.headers.get("authorization") || "";
      const provided = auth.startsWith("Bearer ") ? auth.slice(7) : "";
      const valid = await constantTimeEqual(provided, env.ADMIN_TOKEN);
      if (!valid) return jsonResponse({ error: "unauthorized" }, 401);
      const jwt = await createApnsJwt(env);
      if (!jwt) return jsonResponse({ error: "apns_not_configured" }, 500);
      const [devicesRaw, brief] = await Promise.all([
        env.POSEIDON_KV.get(KV_DEVICES_KEY, "json"),
        env.POSEIDON_KV.get(KV_BRIEF_KEY, "json"),
      ]);
      const devices = Array.isArray(devicesRaw) ? devicesRaw : [];
      const title = "Menteşe · Poseidon Test Bildirimi";
      const body = brief?.text?.headline || "APNs sunucu bildirimleri başarıyla aktif!";
      const results = [];
      for (const dev of devices) {
        const r = await sendApnsPush(dev, title, body, "test", env, jwt);
        results.push({ tokenPrefix: dev.token.slice(0, 8), isSandbox: Boolean(dev.isSandbox), ok: r.ok, status: r.status, detail: r.detail || null });
      }
      return jsonResponse({ ok: true, sentTo: results.length, title, body, results });
    }

    return jsonResponse({ error: "not_found" }, 404);
  },

  async scheduled(controller, env, ctx) {
    ctx.waitUntil(runPipeline(env, false));
  },
};

// MARK: - Small Utilities

function round1(n) {
  return Math.round(n * 10) / 10;
}

function validNum(v, min, max) {
  return typeof v === "number" && Number.isFinite(v) && v >= min && v <= max;
}

function wmoTurkish(code) {
  if (code === 0 || code === 1) return "açık";
  if (code === 2) return "parçalı bulutlu";
  if (code === 3) return "kapalı";
  if (code === 45 || code === 48) return "sisli";
  if ([51, 53, 55, 56, 57, 61, 63, 65, 80, 81, 82].includes(code)) return "yağmur";
  if ([66, 67].includes(code)) return "yağmur ve kar";
  if ([71, 73, 75, 77, 85, 86].includes(code)) return "kar";
  if ([95, 96, 99].includes(code)) return "gök gürültülü sağanak";
  return "bulutlu";
}

function friendlyModelName(model) {
  if (model.includes("3.8-flash")) return "Gemini 3.8 Flash";
  if (model.includes("3.5-flash-lite")) return "Gemini 3.5 Lite";
  if (model.includes("4-hydrogen")) return "Gemini 4";
  return model;
}

function corsHeaders() {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET, POST, DELETE, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type, Authorization",
  };
}

function jsonResponse(data, status = 200, cacheControl = "no-store") {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": cacheControl,
      ...corsHeaders(),
    },
  });
}

function base64UrlEncode(str) {
  return base64UrlEncodeBytes(new TextEncoder().encode(str));
}

function base64UrlEncodeBytes(bytes) {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) binary += String.fromCharCode(bytes[i]);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

async function constantTimeEqual(a, b) {
  const enc = new TextEncoder();
  const aBytes = enc.encode(a);
  const bBytes = enc.encode(b);
  if (aBytes.length !== bBytes.length || aBytes.length === 0) return false;
  const aHash = await crypto.subtle.digest("SHA-256", aBytes);
  const bHash = await crypto.subtle.digest("SHA-256", bBytes);
  const av = new Uint8Array(aHash);
  const bv = new Uint8Array(bHash);
  let diff = 0;
  for (let i = 0; i < av.length; i++) diff |= av[i] ^ bv[i];
  return diff === 0;
}

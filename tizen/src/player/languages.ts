// Language names for the track pickers: Chromium 69 has no Intl.DisplayNames (M81). The
// languages films and series come in; others show their code.

const names: Record<string, string> = {
  ar: "Arabic", bg: "Bulgarian", ca: "Catalan", cs: "Czech", cy: "Welsh", da: "Danish",
  de: "German", el: "Greek", en: "English", es: "Spanish", et: "Estonian", eu: "Basque",
  fa: "Persian", fi: "Finnish", fil: "Filipino", fr: "French", ga: "Irish", gl: "Galician",
  he: "Hebrew", hi: "Hindi", hr: "Croatian", hu: "Hungarian", id: "Indonesian", is: "Icelandic",
  it: "Italian", ja: "Japanese", ko: "Korean", lt: "Lithuanian", lv: "Latvian", ms: "Malay",
  nb: "Norwegian", nl: "Dutch", no: "Norwegian", pl: "Polish", pt: "Portuguese", ro: "Romanian",
  ru: "Russian", sk: "Slovak", sl: "Slovenian", sr: "Serbian", sv: "Swedish", ta: "Tamil",
  te: "Telugu", th: "Thai", tr: "Turkish", uk: "Ukrainian", vi: "Vietnamese", zh: "Chinese",
};

// ISO 639-2 to 639-1 for the codes above (both forms); AVPlay gives audio three letters.
const three: Record<string, string> = {
  ara: "ar", bul: "bg", cat: "ca", cze: "cs", ces: "cs", wel: "cy", cym: "cy", dan: "da",
  ger: "de", deu: "de", gre: "el", ell: "el", eng: "en", spa: "es", est: "et", baq: "eu",
  eus: "eu", per: "fa", fas: "fa", fin: "fi", fre: "fr", fra: "fr", gle: "ga", glg: "gl",
  heb: "he", hin: "hi", hrv: "hr", hun: "hu", ind: "id", ice: "is", isl: "is", ita: "it",
  jpn: "ja", kor: "ko", lit: "lt", lav: "lv", may: "ms", msa: "ms", nob: "nb", nor: "no",
  dut: "nl", nld: "nl", pol: "pl", por: "pt", rum: "ro", ron: "ro", rus: "ru", slo: "sk",
  slk: "sk", slv: "sl", srp: "sr", swe: "sv", tam: "ta", tel: "te", tha: "th", tur: "tr",
  ukr: "uk", vie: "vi", chi: "zh", zho: "zh",
};

/** "eng", "en", "en-US", "po " → "en", "pt"…; "" when there's none. */
export function languageCode(tag: string): string {
  const t = tag.trim().toLowerCase().replace("_", "-").split("-")[0];
  if (!t || t === "und") return "";
  // AVPlay pads and cuts subtitle languages to two letters ("po" is Portuguese).
  if (t === "po") return "pt";
  return three[t] ?? t;
}

/** "English", or the code itself; null when there's none. */
export function languageName(tag: string): string | null {
  const code = languageCode(tag);
  return code ? names[code] ?? code : null;
}

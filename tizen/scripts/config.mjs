// dist/config.xml and the icon: config.xml with the apps' shared version (gradle.properties).
import { copyFileSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = join(dirname(fileURLToPath(import.meta.url)), "..");
const props = readFileSync(join(here, "..", "gradle.properties"), "utf8");
const name = /^takeout\.versionName=(.+)$/m.exec(props)?.[1].trim() ?? "0.0.0";
// Tizen wants x.y.z, digits only: "3.3.0-dev" is 3.3.0.
const version = (/^\d+\.\d+\.\d+/.exec(name) ?? ["0.0.0"])[0];
const xml = readFileSync(join(here, "config.xml"), "utf8").replace("@VERSION@", version);
writeFileSync(join(here, "dist", "config.xml"), xml);
copyFileSync(join(here, "icon.png"), join(here, "dist", "icon.png"));
console.log(`config: version ${version}`);

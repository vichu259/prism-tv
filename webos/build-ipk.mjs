#!/usr/bin/env node
/**
 * Builds an LG webOS TV .ipk package containing:
 *   - Web App:  usr/palm/applications/tv.prism.app/
 *   - Service:  usr/palm/services/tv.prism.app.service/
 *   - Package:  usr/palm/packages/tv.prism.app/packageinfo.json
 *
 * Uses `ares-package` if installed globally, otherwise constructs the exact
 * standard webOS ar/tar.gz .ipk archive with zero external npm dependencies.
 */
import fs from "node:fs";
import path from "node:path";
import os from "node:os";
import { execFileSync, spawnSync } from "node:child_process";
import { fileURLToPath } from "node:url";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const appDir = path.join(__dirname, "app");
const serviceDir = path.join(__dirname, "service");
const distDir = path.join(__dirname, "dist");

const appInfo = JSON.parse(fs.readFileSync(path.join(appDir, "appinfo.json"), "utf8"));
const pkgId = appInfo.id;
const version = appInfo.version;
const serviceId = JSON.parse(fs.readFileSync(path.join(serviceDir, "services.json"), "utf8")).id;

fs.mkdirSync(distDir, { recursive: true });
const outIpk = path.join(distDir, `${pkgId}_${version}_all.ipk`);

// Prefer official ares-package if installed
const hasAres = spawnSync("which", ["ares-package"]).status === 0;
if (hasAres) {
  execFileSync("ares-package", [appDir, serviceDir, "-o", distDir], { stdio: "inherit" });
  console.log("Built via ares-package:", outIpk);
  process.exit(0);
}

// Standard webOS .ipk builder (ar archive of debian-binary + control.tar.gz + data.tar.gz)
const tmp = fs.mkdtempSync(path.join(distDir, ".tmp-ipk-"));
const dataRoot = path.join(tmp, "data");
const ctrlRoot = path.join(tmp, "control");

const appDst = path.join(dataRoot, "usr", "palm", "applications", pkgId);
const svcDst = path.join(dataRoot, "usr", "palm", "services", serviceId);
const pkgDst = path.join(dataRoot, "usr", "palm", "packages", pkgId);

fs.mkdirSync(appDst, { recursive: true });
fs.mkdirSync(svcDst, { recursive: true });
fs.mkdirSync(pkgDst, { recursive: true });
fs.mkdirSync(ctrlRoot, { recursive: true });

fs.cpSync(appDir, appDst, { recursive: true });
fs.cpSync(serviceDir, svcDst, { recursive: true });

const packageInfo = {
  id: pkgId,
  version,
  app: pkgId,
  services: [serviceId],
};
fs.writeFileSync(path.join(pkgDst, "packageinfo.json"), JSON.stringify(packageInfo, null, 2) + "\n");

// Compute installed size in bytes
function dirSize(dir) {
  let total = 0;
  for (const ent of fs.readdirSync(dir, { withFileTypes: true })) {
    const p = path.join(dir, ent.name);
    total += ent.isDirectory() ? dirSize(p) : fs.statSync(p).size;
  }
  return total;
}
const installedSize = dirSize(dataRoot);

const controlText = [
  `Package: ${pkgId}`,
  `Version: ${version}`,
  `Section: misc`,
  `Priority: optional`,
  `Architecture: all`,
  `Installed-Size: ${installedSize}`,
  `Maintainer: Prism TV <support@prism.tv>`,
  `Description: Prism TV IPTV player for LG webOS`,
  `webOS-Package-Format-Version: 2`,
  `webOS-Packager-Version: 1.0.0`,
  "",
].join("\n");
fs.writeFileSync(path.join(ctrlRoot, "control"), controlText);

const debBin = path.join(tmp, "debian-binary");
const ctrlTar = path.join(tmp, "control.tar.gz");
const dataTar = path.join(tmp, "data.tar.gz");
fs.writeFileSync(debBin, "2.0\n");

// COPYFILE_DISABLE=1 avoids macOS ._* AppleDouble metadata files inside the tarballs
const env = { ...process.env, COPYFILE_DISABLE: "1" };
execFileSync("tar", ["-czf", ctrlTar, "-C", ctrlRoot, "."], { env });
execFileSync("tar", ["-czf", dataTar, "-C", dataRoot, "."], { env });

if (fs.existsSync(outIpk)) fs.unlinkSync(outIpk);
execFileSync("ar", ["-q", outIpk, debBin, ctrlTar, dataTar], { env });

fs.rmSync(tmp, { recursive: true, force: true });
const stat = fs.statSync(outIpk);
console.log(`Built LG webOS IPK: ${outIpk} (${(stat.size / 1024).toFixed(1)} KB)`);

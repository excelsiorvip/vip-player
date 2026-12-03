// Daily copies of the database in DATA_DIR/backups, the newest KEEP kept.

import fs from 'node:fs';
import path from 'node:path';

export const KEEP = 14;
const NAME = /^panel-\d{4}-\d{2}-\d{2}(-\d{6})?\.db$/;

export function backupDir(dataDir) {
  return path.join(dataDir, 'backups');
}

export function listBackups(dataDir) {
  const dir = backupDir(dataDir);
  if (!fs.existsSync(dir)) return [];
  return fs.readdirSync(dir)
    .filter((f) => NAME.test(f))
    .map((f) => {
      const st = fs.statSync(path.join(dir, f));
      return { name: f, size: st.size, at: st.mtimeMs };
    })
    .sort((a, b) => b.at - a.at);
}

export const isBackupName = (n) => NAME.test(String(n));

/** Copies the live database (safe while it is in use) and removes old copies. */
export async function makeBackup(db, dataDir, now = new Date()) {
  const dir = backupDir(dataDir);
  fs.mkdirSync(dir, { recursive: true });
  const day = now.toISOString().slice(0, 10);
  const time = now.toISOString().slice(11, 19).replace(/:/g, '');
  // One file per day for the automatic backup; a manual one the same day gets the time added.
  let name = `panel-${day}.db`;
  if (fs.existsSync(path.join(dir, name))) name = `panel-${day}-${time}.db`;
  const tmp = path.join(dir, name + '.part');
  await db.backup(tmp);
  fs.renameSync(tmp, path.join(dir, name));
  for (const old of listBackups(dataDir).slice(KEEP)) fs.rmSync(path.join(dir, old.name), { force: true });
  return name;
}

/** Makes a backup when the newest is older than a day; checks every hour. */
export function scheduleBackups(db, dataDir, onError = console.error) {
  const tick = async () => {
    try {
      const newest = listBackups(dataDir)[0];
      if (!newest || Date.now() - newest.at > 23.5 * 3600_000) await makeBackup(db, dataDir);
    } catch (e) {
      onError(e);
    }
  };
  setTimeout(tick, 60_000).unref();
  setInterval(tick, 3600_000).unref();
}

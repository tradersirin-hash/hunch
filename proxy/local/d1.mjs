// A small Cloudflare D1 stand-in over node:sqlite, for the local runner and the tests.

import { DatabaseSync } from "node:sqlite";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const SCHEMA = fileURLToPath(new URL("../schema.sql", import.meta.url));

export function openD1(path = ":memory:") {
  const db = new DatabaseSync(path);
  db.exec(readFileSync(SCHEMA, "utf8"));
  const plain = (row) => (row ? { ...row } : null);
  return {
    raw: db,
    prepare(sql) {
      const st = db.prepare(sql);
      const make = (params) => ({
        bind: (...p) => make(p.map((v) => (v === undefined ? null : v))),
        all: async () => ({ results: st.all(...params).map(plain) }),
        first: async () => plain(st.get(...params)),
        run: async () => {
          const r = st.run(...params);
          return { meta: { changes: r.changes } };
        },
      });
      return make([]);
    },
  };
}

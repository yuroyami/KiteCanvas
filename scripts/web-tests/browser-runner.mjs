// The page half of browser.mjs. It reports through the console, which browser.mjs reads.
import { collectTests, loadTests, resultLine, runTests } from "./harness.mjs";

const query = new URLSearchParams(location.search);

/** Waits for the Skiko runtime when the module links it: its functions work only after skiko.wasm loads. */
async function awaitSkiko(entry) {
  const skiko = new URL("skiko.mjs", new URL(entry, location.href)).href;
  if (!(await fetch(skiko, { method: "HEAD" })).ok) return;
  // On JS, Skiko's Kotlin code calls the runtime through globals. This file of the runtime sets them.
  const globals = new URL("js-skiko-reexport-symbols.mjs", skiko).href;
  if ((await fetch(globals, { method: "HEAD" })).ok) await import(globals);
  await (await import(skiko)).awaitSkiko;
}

try {
  const root = collectTests();
  await awaitSkiko(query.get("entry"));
  await loadTests(query.get("entry"));
  const counts = await runTests(root, (line) => console.log(line));
  console.log(resultLine(counts));
} catch (error) {
  console.log(`Failed to load the tests: ${error?.stack ?? error}`);
  console.log(resultLine({ passed: 0, failed: 1, ignored: 0 }));
}

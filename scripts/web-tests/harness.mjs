// Runs the tests of one linked Kotlin/JS or Kotlin/Wasm test module in a browser.
// kotlin-test reports its tests to Mocha-style describe/it functions when they exist. This file defines
// them, collects the tests, then runs them one at a time, each under a time limit.

/** Defines describe, it, xdescribe and xit, and returns the root of the test tree that they fill. */
export function collectTests() {
  const root = { name: "", children: [], skipped: false };
  let current = root;

  function suite(name, body, skipped) {
    const node = { name, children: [], skipped: skipped || current.skipped };
    current.children.push(node);
    const parent = current;
    current = node;
    try {
      body();
    } finally {
      current = parent;
    }
  }

  globalThis.describe = (name, body) => suite(name, body, false);
  globalThis.xdescribe = (name, body) => suite(name, body, true);
  globalThis.it = (name, body) => current.children.push({ name, body, skipped: current.skipped });
  globalThis.xit = (name, body) => current.children.push({ name, body, skipped: true });
  // A Kotlin/Wasm test module reads this object at its start. The Kotlin Gradle plugin's runner defined it.
  globalThis.kotlinTest ??= { adapterTransformer: (adapter) => adapter };
  return root;
}

/** Imports the linked test module. A Kotlin/Wasm module declares its tests only when startUnitTests runs. */
export async function loadTests(entry) {
  const module = await import(entry);
  if (typeof module.startUnitTests === "function") module.startUnitTests();
}

/** How long one test may take before it fails as timed out. */
export const TEST_TIMEOUT_MS = 5 * 60 * 1000;

/** [body]'s result, or a rejection naming the limit once [limitMs] pass. */
export function withTimeLimit(body, limitMs) {
  let timer;
  const limit = new Promise((_, reject) => {
    timer = setTimeout(() => reject(new Error(`timed out after ${limitMs} ms`)), limitMs);
  });
  return Promise.race([Promise.resolve().then(body), limit]).finally(() => clearTimeout(timer));
}

/** Runs every test under [root] and returns the counts. [log] receives one line for each test. */
export async function runTests(root, log, limitMs = TEST_TIMEOUT_MS) {
  const counts = { passed: 0, failed: 0, ignored: 0 };

  async function run(node, path) {
    for (const child of node.children) {
      const name = path ? `${path}.${child.name}` : child.name;
      if (child.children) {
        await run(child, name);
      } else if (child.skipped) {
        counts.ignored++;
        log(`Ignored ${name}`);
      } else {
        try {
          // An asynchronous test, such as one that uses runTest, returns a promise.
          await withTimeLimit(child.body, limitMs);
          counts.passed++;
        } catch (error) {
          counts.failed++;
          log(`Failed ${name}: ${error?.stack ?? error}`);
        }
      }
    }
  }

  await run(root, "");
  return counts;
}

/** The last line of a run, which run.py reads. */
export function resultLine(counts) {
  return `RESULT ${counts.passed} passed, ${counts.failed} failed, ${counts.ignored} ignored`;
}

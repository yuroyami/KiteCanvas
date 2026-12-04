// The page half of browser.mjs. It reports through the console, which browser.mjs reads.
import { collectTests, loadTests, resultLine, runTests } from "./harness.mjs";

const query = new URLSearchParams(location.search);

try {
  const root = collectTests();
  await loadTests(query.get("entry"));
  const counts = await runTests(root, (line) => console.log(line));
  console.log(resultLine(counts));
} catch (error) {
  console.log(`Failed to load the tests: ${error?.stack ?? error}`);
  console.log(resultLine({ passed: 0, failed: 1, ignored: 0 }));
}

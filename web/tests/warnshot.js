const { chromium } = require("playwright");
(async () => {
  const b = await chromium.launch(); const p = await (await b.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2 })).newPage();
  const A = "http://localhost:3100";
  await p.goto(A + "/login"); await p.fill("input[autocomplete=name]", "זוהר"); await p.fill("input[type=email]", `w${Date.now()}@x.com`); await p.fill("input[type=password]", "password123");
  await p.click("button.btn-primary.wide"); await p.waitForSelector(".choice-card");
  await p.click(".choice-card >> nth=0"); await p.fill('[aria-label="קוד הורה"]', "2580"); await p.fill('[aria-label="אימות קוד הורה"]', "2580");
  await p.click('button:has-text("המשך")'); await p.waitForSelector(".kid.add");
  await p.click(".kid.add"); await p.fill(".modal input", "זוהר ילד"); await p.click('.modal button:has-text("המשך לחיבור")'); await p.waitForSelector(".modal .code"); await p.click(".modal .close");
  await p.waitForSelector(".kid:not(.add)");
  const card = await p.textContent(".kid:not(.add)"); console.log("card has warning:", card.includes("לא מחובר"));
  await p.click(".kid:not(.add)"); await p.waitForSelector(".warn-box");
  console.log("child page warning:", await p.textContent(".warn-box"));
  await p.screenshot({ path: "web_warn.png" }); await b.close();
})();

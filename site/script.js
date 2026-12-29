(function () {
  "use strict";

  const THEME_KEY = "cv_site_theme";
  const DEMO_PIN = "1337";

  // --- Theme toggle ---
  const root = document.documentElement;
  const savedTheme = localStorage.getItem(THEME_KEY);
  if (savedTheme === "light" || savedTheme === "dark") {
    root.setAttribute("data-theme", savedTheme);
  } else if (window.matchMedia && window.matchMedia("(prefers-color-scheme: light)").matches) {
    root.setAttribute("data-theme", "light");
  }

  const themeBtn = document.getElementById("themeToggle");
  if (themeBtn) {
    themeBtn.addEventListener("click", () => {
      const next = root.getAttribute("data-theme") === "dark" ? "light" : "dark";
      root.setAttribute("data-theme", next);
      localStorage.setItem(THEME_KEY, next);
    });
  }

  // --- Copy repository URL ---
  const copyBtn = document.getElementById("copyRepoBtn");
  const repoText = document.getElementById("repoUrlText");
  if (copyBtn && repoText) {
    copyBtn.addEventListener("click", async () => {
      const url = repoText.textContent.trim();
      try {
        await navigator.clipboard.writeText(url);
        copyBtn.textContent = "Copied!";
        setTimeout(() => (copyBtn.textContent = "Copy URL"), 1800);
      } catch {
        const range = document.createRange();
        range.selectNodeContents(repoText);
        const sel = window.getSelection();
        sel.removeAllRanges();
        sel.addRange(range);
        copyBtn.textContent = "Selected";
        setTimeout(() => (copyBtn.textContent = "Copy URL"), 1800);
      }
    });
  }

  // --- Safe recursive-descent demo calculator (no eval / no Function) ---
  const exprEl = document.getElementById("calcExpression");
  const historyEl = document.getElementById("calcHistory");
  const previewEl = document.getElementById("calcPreview");
  const demoCalcView = document.getElementById("demoCalculator");
  const demoVaultView = document.getElementById("demoVault");
  const demoLockBtn = document.getElementById("demoLockBtn");

  if (!exprEl || !demoCalcView || !demoVaultView) return;

  const OPS = new Set(["+", "-", "×", "÷"]);
  let expression = "";
  let hasEvaluated = false;

  function evaluateSafe(raw) {
    const cleaned = raw.trim().replaceAll("×", "*").replaceAll("÷", "/").replaceAll("−", "-");
    if (!cleaned || cleaned.length > 48) return { error: "Malformed" };

    let pos = 0;
    const peek = () => (pos < cleaned.length ? cleaned[pos] : null);

    function parseNumber() {
      const start = pos;
      let dots = 0;
      let digits = 0;
      while (pos < cleaned.length) {
        const ch = cleaned[pos];
        if (ch >= "0" && ch <= "9") {
          digits++;
          pos++;
        } else if (ch === ".") {
          if (++dots > 1) throw new Error("Malformed");
          pos++;
        } else {
          break;
        }
      }
      if (!digits) throw new Error("Malformed");
      return Number(cleaned.slice(start, pos));
    }

    function parseFactor() {
      const ch = peek();
      if (ch === "+") {
        pos++;
        return parseFactor();
      }
      if (ch === "-") {
        pos++;
        const inner = parseFactor();
        return { value: -inner.value, isPercent: inner.isPercent };
      }
      let value;
      if (ch === "(") {
        pos++;
        value = parseExpression();
        if (peek() !== ")") throw new Error("Malformed");
        pos++;
      } else {
        value = parseNumber();
      }
      let isPercent = false;
      while (peek() === "%") {
        pos++;
        value /= 100;
        isPercent = true;
      }
      return { value, isPercent };
    }

    function parseTerm() {
      let first = parseFactor();
      let val = first.value;
      let isPercent = first.isPercent;
      while (peek() === "*" || peek() === "/") {
        const op = cleaned[pos++];
        isPercent = false;
        const rhs = parseFactor().value;
        if (op === "/") {
          if (rhs === 0) throw new Error("Cannot divide by zero");
          val /= rhs;
        } else {
          val *= rhs;
        }
      }
      return { value: val, isPercent };
    }

    function parseExpression() {
      let left = parseTerm().value;
      while (peek() === "+" || peek() === "-") {
        const op = cleaned[pos++];
        const rhs = parseTerm();
        const rightVal = rhs.isPercent ? left * rhs.value : rhs.value;
        left = op === "+" ? left + rightVal : left - rightVal;
      }
      return left;
    }

    try {
      const num = parseExpression();
      if (pos !== cleaned.length || !Number.isFinite(num)) {
        return { error: "Malformed" };
      }
      const rounded = Number(num.toPrecision(12));
      return { value: String(rounded) };
    } catch (e) {
      return { error: e.message || "Error" };
    }
  }

  function currentNumberStart(str) {
    let i = str.length;
    while (i > 0 && ((str[i - 1] >= "0" && str[i - 1] <= "9") || str[i - 1] === ".")) i--;
    return i;
  }

  function render() {
    exprEl.textContent = expression || "0";
    const last = expression.slice(-1);
    const hasOp = /[+\-×÷%]/.test(expression);
    if (!expression || !hasOp || OPS.has(last) || last === ".") {
      previewEl.textContent = "";
      return;
    }
    const res = evaluateSafe(expression);
    previewEl.textContent = res.value !== undefined ? "= " + res.value : "";
  }

  demoCalcView.querySelectorAll(".key").forEach((btn) => {
    btn.addEventListener("click", () => {
      const digit = btn.dataset.digit;
      const op = btn.dataset.op;
      const action = btn.dataset.action;

      if (digit !== undefined) {
        if (hasEvaluated) {
          expression = "";
          hasEvaluated = false;
        }
        const token = expression.slice(currentNumberStart(expression));
        if (token === "0" && digit === "0") return;
        expression = token === "0" ? expression.slice(0, -1) + digit : expression + digit;
      } else if (op !== undefined) {
        hasEvaluated = false;
        if (!expression) {
          if (op === "-") expression = "-";
        } else if (OPS.has(expression.slice(-1))) {
          expression = expression.slice(0, -1) + op;
        } else {
          expression += op;
        }
      } else if (action === "clear") {
        expression = "";
        historyEl.textContent = "";
        previewEl.textContent = "";
        hasEvaluated = false;
      } else if (action === "backspace") {
        expression = expression.slice(0, -1);
        hasEvaluated = false;
      } else if (action === "decimal") {
        if (hasEvaluated) {
          expression = "";
          hasEvaluated = false;
        }
        const token = expression.slice(currentNumberStart(expression));
        if (!token.includes(".")) {
          const last = expression.slice(-1);
          expression += !expression || OPS.has(last) ? "0." : ".";
        }
      } else if (action === "percent") {
        if (expression && /\d/.test(expression.slice(-1))) {
          expression += "%";
          hasEvaluated = false;
        }
      } else if (action === "sign") {
        if (!expression) expression = "-";
        else if (expression === "-") expression = "";
        else if (/^\d+(\.\d+)?$/.test(expression)) expression = "-" + expression;
        else if (/^-\d+(\.\d+)?$/.test(expression)) expression = expression.slice(1);
        hasEvaluated = false;
      } else if (action === "equals") {
        if (!expression) return;
        // Exact unambiguous PIN check matching the Android app: fresh digits only.
        if (!hasEvaluated && expression === DEMO_PIN && /^\d+$/.test(expression)) {
          expression = "";
          historyEl.textContent = "";
          previewEl.textContent = "";
          demoCalcView.classList.add("hidden");
          demoVaultView.classList.remove("hidden");
          return;
        }
        const res = evaluateSafe(expression);
        if (res.value !== undefined) {
          historyEl.textContent = expression;
          expression = res.value;
          previewEl.textContent = "";
          hasEvaluated = true;
        } else {
          previewEl.textContent = res.error;
        }
      }
      render();
    });
  });

  if (demoLockBtn) {
    demoLockBtn.addEventListener("click", () => {
      demoVaultView.classList.add("hidden");
      demoCalcView.classList.remove("hidden");
      render();
    });
  }

  render();
})();

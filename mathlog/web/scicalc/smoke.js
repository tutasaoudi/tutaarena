// Smoke test for the generated calculator (web/scicalc/dist/app.js).
//
//   node web/scicalc/smoke.js web/scicalc/dist/app.js
//
// Every probe runs in its own child process with a timeout, so an infinite
// loop in the generated JS is reported (with the offending function's source)
// instead of hanging the build.
"use strict";
var fs = require("fs");
var cp = require("child_process");

var appPath = process.argv[2];
var mode = process.argv[3]; // undefined | "--probe" | "--dump"
var arg = process.argv[4];

// name, args, expected (undefined = only "terminates without throwing")
var PROBES = [
  ["is_space", [""], false],
  ["is_space", [" "], true],
  ["is_digit", [""], false],
  ["is_digit", ["7"], true],
  ["is_alpha", ["x"], true],
  ["is_alnum", ["+"], false],
  ["ch", ["ab", 1], "b"],
  ["ch", ["ab", 5], ""],
  ["skip_ws", ["  x", 0], 2],
  ["skip_ws", ["", 0], 0],
  ["digit_val", ["7"], 7],
  ["find_char", ["a=b;", "=", 0], 1],
  ["end_digits", ["12+", 0], 2],
  ["end_number", ["12.5e3+", 0], 6],
  ["val_number", ["12.5e3", 0], 12500],
  ["end_ident", ["foo(", 0], 3],
  ["fn_arity", ["sqrt"], 1],
  ["is_const", ["pi"], true],
  ["pow10_i", [3], 1000],
  ["pow10_i", [-2], 0.01],
  ["err_value", []],
  ["is_err", [1], false],
  ["fabs", [-2], 2],
  ["ml_exp", [0], 1],
  ["ml_ln", [1]],
  ["ml_pow", [2, 10], 1024],
  ["ml_fact", [5], 120],
  ["arith", ["+", 2, 3], 5],
  ["apply1", ["sqrt", 16], 4],
  ["env_set", ["", "x", "15"], "x=15;"],
  ["env_find", ["x=15;", "x"], 0],
  ["env_value", ["x=15;", "x"], 15],
  ["end_atom", ["42", 0, ""], 2],
  ["end_expr", ["2 + 3 * 4", 0, ""], 9],
  ["val_atom", ["42", 0, ""], 42],
  ["val_expr", ["2 + 3 * 4", 0, ""], 14],
  ["clean", [0.30000000000000004], 0.3],
  ["calc_check", ["2 +", ""], "syntax error"],
  ["calc_check", ["2 $", ""], "unexpected '$'"],
  ["calc", ["2 + 3 * 4", ""], 14],
  ["calc", ["10 / 4", ""], 2.5],
  ["calc", ["2 ^ 10", ""], 1024],
  ["calc", ["sqrt(16) + 5!", ""], 124],
  ["calc", ["0.1 + 0.2", ""], 0.3],
  ["calc", ["-2 ^ 2", ""], -4],
  ["calc", ["x * 2 + 5", "x=2 + 3 * 4;"], 33],
  ["stmt_is_assign", ["y = x + 1"], true],
  ["stmt_name", ["y = x + 1"], "y"],
  ["stmt_expr", ["y = x + 1"], " x + 1"],
  ["main", []],
];

function loadApp() {
  var src = fs.readFileSync(appPath, "utf8");
  // app.js calls main() at load time (`ml_main();` trailer): drop that call so
  // a hang inside main() is attributed to the `main` probe, not to every probe
  src = src.replace(/^ml_main\(\);\s*$/m, "");
  // silence any remaining output
  var origWrite = process.stdout.write.bind(process.stdout);
  var captured = [];
  process.stdout.write = function (s) { captured.push(s); return true; };
  try {
    (0, eval)(src);
  } finally {
    process.stdout.write = origWrite;
  }
  return captured.join("");
}

if (mode === "--probe") {
  var p = PROBES[Number(arg)];
  loadApp();
  var fn = global[p[0]];
  if (typeof fn !== "function") { console.log("MISSING"); process.exit(3); }
  var origWrite = process.stdout.write.bind(process.stdout);
  process.stdout.write = function () { return true; }; // e.g. main() prints
  var got = fn.apply(null, p[1]);
  process.stdout.write = origWrite;
  console.log(JSON.stringify(got === undefined ? null : got));
  process.exit(0);
}

if (mode === "--dump") {
  loadApp();
  var f = global[arg];
  console.log(typeof f === "function" ? f.toString() : "(no such function: " + arg + ")");
  process.exit(0);
}

// driver -------------------------------------------------------------------
var bad = 0;
var dumped = {};
function dump(name) {
  if (dumped[name]) return;
  dumped[name] = true;
  var r = cp.spawnSync(process.execPath, [__filename, appPath, "--dump", name], { encoding: "utf8", timeout: 20000 });
  console.error("---- generated source of " + name + " ----\n" + (r.stdout || r.stderr));
}

PROBES.forEach(function (p, i) {
  var label = p[0] + "(" + p[1].map(function (a) { return JSON.stringify(a); }).join(", ") + ")";
  var r = cp.spawnSync(process.execPath, [__filename, appPath, "--probe", String(i)], { encoding: "utf8", timeout: 4000 });
  if (r.error && r.error.code === "ETIMEDOUT") {
    bad++;
    console.error("HANG  " + label + " (timeout)");
    dump(p[0]);
    return;
  }
  if (r.status !== 0) {
    bad++;
    console.error("CRASH " + label + "\n" + (r.stderr || "").split("\n").slice(0, 12).join("\n"));
    dump(p[0]);
    return;
  }
  var got = JSON.parse(r.stdout.trim() || "null");
  if (p.length > 2 && got !== p[2]) {
    bad++;
    console.error("FAIL  " + label + " => " + JSON.stringify(got) + " expected " + JSON.stringify(p[2]));
    dump(p[0]);
    return;
  }
  console.log("ok    " + label + (p.length > 2 ? "" : " => " + JSON.stringify(got)));
});

// the demo printed by main() at load time
var demo = cp.spawnSync(process.execPath, ["-e",
  'var fs=require("fs");var o=[];var w=process.stdout.write.bind(process.stdout);' +
  'process.stdout.write=function(s){o.push(s);return true};(0,eval)(fs.readFileSync(process.argv[1],"utf8"));' +
  'process.stdout.write=w;process.stdout.write(o.join(""));', appPath], { encoding: "utf8", timeout: 4000 });
if (demo.status === 0 && demo.stdout.indexOf("2 + 3 * 4 =\n14\n") >= 0) {
  console.log("ok    main() demo output");
} else {
  bad++;
  console.error("FAIL  main() demo output:\n" + (demo.stdout || "") + (demo.stderr || "") + (demo.error ? String(demo.error) : ""));
}

console.log(bad ? "smoke test FAILED (" + bad + " problems)" : "smoke test OK (" + PROBES.length + " probes)");
process.exit(bad ? 1 : 0);

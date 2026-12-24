(function () {
  "use strict";

  const menuToggle = document.getElementById("menuToggle");
  const siteNav = document.getElementById("siteNav");
  const copyBuildBtn = document.getElementById("copyBuildBtn");
  const buildSnippet = document.getElementById("buildSnippet");

  // Mobile nav toggle
  menuToggle?.addEventListener("click", () => {
    const open = siteNav.classList.toggle("open");
    menuToggle.setAttribute("aria-expanded", String(open));
  });

  siteNav?.querySelectorAll("a").forEach((link) => {
    link.addEventListener("click", () => {
      siteNav.classList.remove("open");
      menuToggle?.setAttribute("aria-expanded", "false");
    });
  });

  // IDE tab switcher
  const tabs = document.querySelectorAll(".ide-tab");
  const views = document.querySelectorAll(".ide-view");

  tabs.forEach((tab) => {
    tab.addEventListener("click", () => {
      const target = tab.getAttribute("data-view");
      tabs.forEach((t) => {
        const isActive = t === tab;
        t.classList.toggle("active", isActive);
        t.setAttribute("aria-selected", String(isActive));
      });
      views.forEach((view) => {
        view.classList.toggle("active", view.id === "view-" + target);
      });
    });
  });

  // Sample file switcher inside Decompiler view
  const samples = {
    telemetry: {
      path: "classes.dex / com.example.inspector.TelemetryClient",
      tag: "JADX output",
      lines: [
        '<span class="ln"> 1</span><span class="kw">package</span> com.example.inspector',
        '<span class="ln"> 2</span>',
        '<span class="ln"> 3</span><span class="kw">import</span> java.net.HttpURLConnection',
        '<span class="ln"> 4</span><span class="kw">import</span> java.net.URL',
        '<span class="ln"> 5</span>',
        '<span class="ln"> 6</span><span class="cm">// Static reconstruction only - sample never executed</span>',
        '<span class="ln"> 7</span><span class="kw">class</span> <span class="ty">TelemetryClient</span>(<span class="kw">private val</span> endpoint: <span class="ty">String</span>) {',
        '<span class="ln"> 8</span>    <span class="kw">fun</span> <span class="fn">sendCrashSummary</span>(msg: <span class="ty">String</span>): <span class="ty">Int</span> {',
        '<span class="ln"> 9</span>        <span class="kw">val</span> body = <span class="st">"""{"content":"Crash: $msg"}"""</span>',
        '<span class="ln">10</span>        <span class="kw">val</span> conn = <span class="ty">URL</span>(endpoint).openConnection() <span class="kw">as</span> <span class="ty">HttpURLConnection</span>',
        '<span class="ln">11</span>        conn.requestMethod = <span class="st">"POST"</span>',
        '<span class="ln">12</span>        conn.doOutput = <span class="kw">true</span>',
        '<span class="ln">13</span>        conn.outputStream.use { it.write(body.toByteArray()) }',
        '<span class="ln">14</span>        <span class="kw">return</span> conn.responseCode',
        '<span class="ln">15</span>    }',
        '<span class="ln">16</span>}'
      ]
    },
    manifest: {
      path: "AndroidManifest.xml",
      tag: "AXML decoded",
      lines: [
        '<span class="ln"> 1</span><span class="cm">&lt;!-- Decoded statically from binary AXML --&gt;</span>',
        '<span class="ln"> 2</span>&lt;<span class="kw">manifest</span> <span class="fn">package</span>=<span class="st">"com.example.inspector"</span>&gt;',
        '<span class="ln"> 3</span>  &lt;<span class="kw">uses-permission</span> <span class="fn">android:name</span>=<span class="st">"android.permission.INTERNET"</span> /&gt;',
        '<span class="ln"> 4</span>',
        '<span class="ln"> 5</span>  &lt;<span class="kw">application</span> <span class="fn">android:allowBackup</span>=<span class="st">"false"</span>&gt;',
        '<span class="ln"> 6</span>    &lt;<span class="kw">activity</span> <span class="fn">android:name</span>=<span class="st">".MainActivity"</span> <span class="fn">android:exported</span>=<span class="st">"true"</span>&gt;',
        '<span class="ln"> 7</span>      &lt;<span class="kw">intent-filter</span>&gt;',
        '<span class="ln"> 8</span>        &lt;<span class="kw">action</span> <span class="fn">android:name</span>=<span class="st">"android.intent.action.MAIN"</span> /&gt;',
        '<span class="ln"> 9</span>        &lt;<span class="kw">category</span> <span class="fn">android:name</span>=<span class="st">"android.intent.category.LAUNCHER"</span> /&gt;',
        '<span class="ln">10</span>      &lt;/<span class="kw">intent-filter</span>&gt;',
        '<span class="ln">11</span>    &lt;/<span class="kw">activity</span>&gt;',
        '<span class="ln">12</span>  &lt;/<span class="kw">application</span>&gt;',
        '<span class="ln">13</span>&lt;/<span class="kw">manifest</span>&gt;'
      ]
    },
    report: {
      path: "bin/Release/ReportService.dll",
      tag: ".NET metadata",
      lines: [
        '<span class="ln"> 1</span><span class="kw">namespace</span> SampleApp.Services;',
        '<span class="ln"> 2</span>',
        '<span class="ln"> 3</span><span class="cm">// Managed assembly inspected without execution</span>',
        '<span class="ln"> 4</span><span class="kw">public sealed class</span> <span class="ty">ReportService</span> {',
        '<span class="ln"> 5</span>    <span class="kw">public string</span> <span class="fn">BuildSummary</span>(<span class="ty">Exception</span> error) {',
        '<span class="ln"> 6</span>        <span class="kw">return</span> <span class="st">$"[{error.GetType().Name}] {error.Message}"</span>;',
        '<span class="ln"> 7</span>    }',
        '<span class="ln"> 8</span>',
        '<span class="ln"> 9</span>    <span class="cm">// No credential or token sources linked to sink</span>',
        '<span class="ln">10</span>    <span class="kw">public bool</span> <span class="fn">IsTelemetryEnabled</span>() =&gt; <span class="kw">true</span>;',
        '<span class="ln">11</span>}'
      ]
    }
  };

  const fileButtons = document.querySelectorAll(".ide-item");
  const ideFilePath = document.getElementById("ideFilePath");
  const ideFileTag = document.getElementById("ideFileTag");
  const ideCode = document.getElementById("ideCode");

  fileButtons.forEach((btn) => {
    btn.addEventListener("click", () => {
      const key = btn.getAttribute("data-file");
      const sample = key ? samples[key] : null;
      if (!sample || !ideFilePath || !ideFileTag || !ideCode) return;

      // Always switch back to Decompiler tab when picking a project file
      tabs.forEach((t) => {
        const isDecomp = t.getAttribute("data-view") === "decompiler";
        t.classList.toggle("active", isDecomp);
        t.setAttribute("aria-selected", String(isDecomp));
      });
      views.forEach((view) => {
        view.classList.toggle("active", view.id === "view-decompiler");
      });

      fileButtons.forEach((b) => b.classList.toggle("active", b === btn));
      ideFilePath.textContent = sample.path;
      ideFileTag.textContent = sample.tag;
      ideCode.innerHTML = "<code>" + sample.lines.join("\n") + "</code>";
    });
  });

  // Copy build commands
  copyBuildBtn?.addEventListener("click", async () => {
    const text = buildSnippet?.innerText?.trim();
    if (!text) return;
    try {
      await navigator.clipboard.writeText(text);
      const prev = copyBuildBtn.textContent;
      copyBuildBtn.textContent = "Copied";
      setTimeout(() => {
        copyBuildBtn.textContent = prev || "Copy";
      }, 1500);
    } catch (_) {
      copyBuildBtn.textContent = "Copy manually";
    }
  });
})();

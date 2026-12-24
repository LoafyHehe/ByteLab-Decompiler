(function () {
  "use strict";

  const root = document.documentElement;
  const themeToggle = document.getElementById("themeToggle");
  const navToggle = document.getElementById("navToggle");
  const primaryNav = document.getElementById("primaryNav");
  const copyBuildBtn = document.getElementById("copyBuildBtn");
  const buildSnippet = document.getElementById("buildSnippet");

  // Restore saved theme
  const savedTheme = localStorage.getItem("bytelab-theme");
  if (savedTheme === "light" || savedTheme === "dark") {
    root.setAttribute("data-theme", savedTheme);
  }

  themeToggle?.addEventListener("click", () => {
    const next = root.getAttribute("data-theme") === "dark" ? "light" : "dark";
    root.setAttribute("data-theme", next);
    try {
      localStorage.setItem("bytelab-theme", next);
    } catch (_) {
      // Ignore storage errors in restricted browsing modes
    }
  });

  // Mobile navigation
  navToggle?.addEventListener("click", () => {
    const isOpen = primaryNav.classList.toggle("open");
    navToggle.setAttribute("aria-expanded", String(isOpen));
  });

  primaryNav?.querySelectorAll("a").forEach((link) => {
    link.addEventListener("click", () => {
      primaryNav.classList.remove("open");
      navToggle?.setAttribute("aria-expanded", "false");
    });
  });

  // Showcase tabs
  const tabs = document.querySelectorAll(".showcase-tab");
  const panels = document.querySelectorAll(".showcase-panel");

  tabs.forEach((tab) => {
    tab.addEventListener("click", () => {
      const targetId = tab.getAttribute("data-panel");
      tabs.forEach((t) => {
        const active = t === tab;
        t.classList.toggle("active", active);
        t.setAttribute("aria-selected", String(active));
      });
      panels.forEach((panel) => {
        panel.classList.toggle("active", panel.id === targetId);
      });
    });
  });

  // Interactive project tree samples inside the Decompiler showcase
  const codeSamples = {
    telemetry: {
      title: "app/src/main/TelemetryClient.kt",
      provenance: "Decompiled Representation",
      html: [
        '<span class="ln"> 1</span> <span class="kw">package</span> com.example.inspector',
        '<span class="ln"> 2</span>',
        '<span class="ln"> 3</span> <span class="kw">import</span> java.net.HttpURLConnection',
        '<span class="ln"> 4</span> <span class="kw">import</span> java.net.URL',
        '<span class="ln"> 5</span>',
        '<span class="ln"> 6</span> <span class="cm">// Reconstructed statically &mdash; never executed by ByteLab</span>',
        '<span class="ln"> 7</span> <span class="kw">class</span> <span class="ty">TelemetryClient</span>(<span class="kw">private val</span> endpoint: <span class="ty">String</span>) {',
        '<span class="ln"> 8</span>     <span class="kw">fun</span> <span class="fn">sendCrashSummary</span>(message: <span class="ty">String</span>): <span class="ty">Boolean</span> {',
        '<span class="ln"> 9</span>         <span class="kw">val</span> payload = <span class="st">"""{"content":"Crash: $message"}"""</span>',
        '<span class="ln">10</span>         <span class="kw">val</span> conn = <span class="ty">URL</span>(endpoint).openConnection() <span class="kw">as</span> <span class="ty">HttpURLConnection</span>',
        '<span class="ln">11</span>         conn.requestMethod = <span class="st">"POST"</span>',
        '<span class="ln">12</span>         conn.doOutput = <span class="kw">true</span>',
        '<span class="ln">13</span>         conn.outputStream.use { it.write(payload.toByteArray()) }',
        '<span class="ln">14</span>         <span class="kw">return</span> conn.responseCode <span class="kw">in</span> <span class="nm">200</span>..<span class="nm">299</span>',
        '<span class="ln">15</span>     }',
        '<span class="ln">16</span> }'
      ].join("\n")
    },
    manifest: {
      title: "AndroidManifest.xml",
      provenance: "Decoded AXML Metadata",
      html: [
        '<span class="ln"> 1</span> <span class="cm">&lt;!-- Decoded statically from binary AXML --&gt;</span>',
        '<span class="ln"> 2</span> &lt;<span class="kw">manifest</span> <span class="fn">package</span>=<span class="st">"com.example.inspector"</span>&gt;',
        '<span class="ln"> 3</span>   &lt;<span class="kw">uses-permission</span> <span class="fn">android:name</span>=<span class="st">"android.permission.INTERNET"</span> /&gt;',
        '<span class="ln"> 4</span>',
        '<span class="ln"> 5</span>   &lt;<span class="kw">application</span> <span class="fn">android:allowBackup</span>=<span class="st">"false"</span>&gt;',
        '<span class="ln"> 6</span>     &lt;<span class="kw">activity</span> <span class="fn">android:name</span>=<span class="st">".MainActivity"</span> <span class="fn">android:exported</span>=<span class="st">"true"</span>&gt;',
        '<span class="ln"> 7</span>       &lt;<span class="kw">intent-filter</span>&gt;',
        '<span class="ln"> 8</span>         &lt;<span class="kw">action</span> <span class="fn">android:name</span>=<span class="st">"android.intent.action.MAIN"</span> /&gt;',
        '<span class="ln"> 9</span>         &lt;<span class="kw">category</span> <span class="fn">android:name</span>=<span class="st">"android.intent.category.LAUNCHER"</span> /&gt;',
        '<span class="ln">10</span>       &lt;/<span class="kw">intent-filter</span>&gt;',
        '<span class="ln">11</span>     &lt;/<span class="kw">activity</span>&gt;',
        '<span class="ln">12</span>   &lt;/<span class="kw">application</span>&gt;',
        '<span class="ln">13</span> &lt;/<span class="kw">manifest</span>&gt;'
      ].join("\n")
    },
    native: {
      title: "lib/arm64-v8a/libbytelab_core.so",
      provenance: "ELF Header & Exports",
      html: [
        '<span class="ln"> 1</span> <span class="cm">// Static ELF inspection summary (Rust native core)</span>',
        '<span class="ln"> 2</span> <span class="kw">Format</span>    : <span class="ty">ELF64</span> (AArch64, Little Endian)',
        '<span class="ln"> 3</span> <span class="kw">Type</span>      : <span class="st">ET_DYN</span> (Shared Object)',
        '<span class="ln"> 4</span> <span class="kw">Exports</span>   :',
        '<span class="ln"> 5</span>   <span class="nm">01</span>  <span class="fn">Java_com_example_core_nativecore_NativeBridge_nativeDiagnosticsJson</span>',
        '<span class="ln"> 6</span>   <span class="nm">02</span>  <span class="fn">Java_com_example_core_nativecore_NativeBridge_nativeSha256File</span>',
        '<span class="ln"> 7</span>   <span class="nm">03</span>  <span class="fn">Java_com_example_core_nativecore_NativeBridge_nativeInspectArchiveEntries</span>',
        '<span class="ln"> 8</span>   <span class="nm">04</span>  <span class="fn">Java_com_example_core_nativecore_NativeBridge_nativeInspectDexHeader</span>',
        '<span class="ln"> 9</span>   <span class="nm">05</span>  <span class="fn">Java_com_example_core_nativecore_NativeBridge_nativeInspectAxmlHeader</span>'
      ].join("\n")
    },
    dotnet: {
      title: "bin/Release/ReportService.dll",
      provenance: "Managed .NET Metadata",
      html: [
        '<span class="ln"> 1</span> <span class="kw">namespace</span> SampleApp.Services;',
        '<span class="ln"> 2</span>',
        '<span class="ln"> 3</span> <span class="cm">// Managed assembly inspected without execution</span>',
        '<span class="ln"> 4</span> <span class="kw">public sealed class</span> <span class="ty">ReportService</span> {',
        '<span class="ln"> 5</span>     <span class="kw">public string</span> <span class="fn">BuildSummary</span>(<span class="ty">Exception</span> error) {',
        '<span class="ln"> 6</span>         <span class="kw">return</span> <span class="st">$"[{error.GetType().Name}] {error.Message}"</span>;',
        '<span class="ln"> 7</span>     }',
        '<span class="ln"> 8</span>',
        '<span class="ln"> 9</span>     <span class="cm">// No credential or token sources linked to this sink</span>',
        '<span class="ln">10</span>     <span class="kw">public bool</span> <span class="fn">IsTelemetryEnabled</span>() =&gt; <span class="kw">true</span>;',
        '<span class="ln">11</span> }'
      ].join("\n")
    }
  };

  const treeNodes = document.querySelectorAll(".wb-node");
  const editorFileTitle = document.getElementById("editorFileTitle");
  const editorProvenance = document.getElementById("editorProvenance");
  const editorCode = document.getElementById("editorCode");

  treeNodes.forEach((node) => {
    node.addEventListener("click", () => {
      const key = node.getAttribute("data-code");
      const sample = key ? codeSamples[key] : null;
      if (!sample || !editorFileTitle || !editorProvenance || !editorCode) return;
      treeNodes.forEach((n) => n.classList.toggle("active", n === node));
      editorFileTitle.textContent = sample.title;
      editorProvenance.textContent = sample.provenance;
      editorCode.innerHTML = "<code>" + sample.html + "</code>";
    });
  });

  // Copy build commands
  copyBuildBtn?.addEventListener("click", async () => {
    const text = buildSnippet?.innerText?.trim();
    if (!text) return;
    try {
      await navigator.clipboard.writeText(text);
      const prev = copyBuildBtn.textContent;
      copyBuildBtn.textContent = "Copied!";
      setTimeout(() => {
        copyBuildBtn.textContent = prev || "Copy";
      }, 1600);
    } catch (_) {
      copyBuildBtn.textContent = "Select manually";
    }
  });
})();

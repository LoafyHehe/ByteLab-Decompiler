(function () {
  "use strict";

  const menuToggle = document.getElementById("menuToggle");
  const mainMenu = document.getElementById("mainMenu");
  const linksSubmenu = document.getElementById("linksSubmenu");
  const submenuTrigger = linksSubmenu?.querySelector(".submenu-trigger");
  const releaseNotesToggle = document.getElementById("releaseNotesToggle");
  const releaseNotes = document.getElementById("release-notes");
  const copyBuildBtn = document.getElementById("copyBuildBtn");
  const buildSnippet = document.getElementById("buildSnippet");
  const scrollToTop = document.getElementById("scrollToTop");

  // Mobile menu toggle
  menuToggle?.addEventListener("click", () => {
    const isOpen = mainMenu.classList.toggle("open");
    menuToggle.setAttribute("aria-expanded", String(isOpen));
  });

  mainMenu?.querySelectorAll("a").forEach((link) => {
    link.addEventListener("click", () => {
      mainMenu.classList.remove("open");
      menuToggle?.setAttribute("aria-expanded", "false");
      linksSubmenu?.classList.remove("open");
      submenuTrigger?.setAttribute("aria-expanded", "false");
    });
  });

  // Links dropdown toggle (mobile & keyboard)
  submenuTrigger?.addEventListener("click", (e) => {
    e.stopPropagation();
    const isOpen = linksSubmenu.classList.toggle("open");
    submenuTrigger.setAttribute("aria-expanded", String(isOpen));
  });

  document.addEventListener("click", () => {
    linksSubmenu?.classList.remove("open");
    submenuTrigger?.setAttribute("aria-expanded", "false");
  });

  // Collapsible Release Notes (matching cutter.re #release-notes collapse)
  releaseNotesToggle?.addEventListener("click", () => {
    if (!releaseNotes) return;
    const isHidden = releaseNotes.hasAttribute("hidden");
    if (isHidden) {
      releaseNotes.removeAttribute("hidden");
    } else {
      releaseNotes.setAttribute("hidden", "");
    }
    releaseNotesToggle.setAttribute("aria-expanded", String(isHidden));
  });

  // Interactive hero workbench file switcher
  const samples = {
    telemetry: {
      tab: "TelemetryClient.kt",
      tag: "JADX",
      lines: [
        '<span class="ln">1</span><span class="kw">package</span> com.example.inspector',
        '<span class="ln">2</span><span class="kw">import</span> java.net.HttpURLConnection',
        '<span class="ln">3</span>',
        '<span class="ln">4</span><span class="cm">// Reconstructed statically</span>',
        '<span class="ln">5</span><span class="kw">class</span> <span class="ty">TelemetryClient</span>(<span class="kw">val</span> url: <span class="ty">String</span>) {',
        '<span class="ln">6</span>  <span class="kw">fun</span> <span class="fn">sendCrash</span>(msg: <span class="ty">String</span>): <span class="ty">Int</span> {',
        '<span class="ln">7</span>    <span class="kw">val</span> body = <span class="st">"{\\"crash\\":\\"$msg\\"}"</span>',
        '<span class="ln">8</span>    <span class="kw">val</span> c = <span class="ty">URL</span>(url).openConnection()',
        '<span class="ln">9</span>    c.requestMethod = <span class="st">"POST"</span>',
        '<span class="ln">10</span>    c.outputStream.write(body.toByteArray())',
        '<span class="ln">11</span>    <span class="kw">return</span> c.responseCode',
        '<span class="ln">12</span>  }',
        '<span class="ln">13</span>}'
      ]
    },
    manifest: {
      tab: "AndroidManifest.xml",
      tag: "AXML",
      lines: [
        '<span class="ln">1</span><span class="cm">&lt;!-- Binary AXML decoded --&gt;</span>',
        '<span class="ln">2</span>&lt;<span class="kw">manifest</span> <span class="fn">package</span>=<span class="st">"com.example.app"</span>&gt;',
        '<span class="ln">3</span>  &lt;<span class="kw">uses-permission</span>',
        '<span class="ln">4</span>    <span class="fn">android:name</span>=<span class="st">"android.permission.INTERNET"</span>/&gt;',
        '<span class="ln">5</span>  &lt;<span class="kw">application</span> <span class="fn">allowBackup</span>=<span class="st">"false"</span>&gt;',
        '<span class="ln">6</span>    &lt;<span class="kw">activity</span> <span class="fn">name</span>=<span class="st">".MainActivity"</span>&gt;',
        '<span class="ln">7</span>      &lt;<span class="kw">intent-filter</span>&gt;',
        '<span class="ln">8</span>        &lt;<span class="kw">action</span> <span class="fn">name</span>=<span class="st">"MAIN"</span>/&gt;',
        '<span class="ln">9</span>        &lt;<span class="kw">category</span> <span class="fn">name</span>=<span class="st">"LAUNCHER"</span>/&gt;',
        '<span class="ln">10</span>      &lt;/<span class="kw">intent-filter</span>&gt;',
        '<span class="ln">11</span>    &lt;/<span class="kw">activity</span>&gt;',
        '<span class="ln">12</span>  &lt;/<span class="kw">application</span>&gt;',
        '<span class="ln">13</span>&lt;/<span class="kw">manifest</span>&gt;'
      ]
    },
    elf: {
      tab: "libbytelab_core.so",
      tag: "ELF64",
      lines: [
        '<span class="ln">1</span><span class="cm">// Rust native core (AArch64)</span>',
        '<span class="ln">2</span><span class="kw">e_ident</span> : 7f 45 4c 46 02 01',
        '<span class="ln">3</span><span class="kw">e_type</span>  : ET_DYN (Shared)',
        '<span class="ln">4</span><span class="kw">e_mach</span>  : EM_AARCH64',
        '<span class="ln">5</span>',
        '<span class="ln">6</span><span class="cm">// Exported JNI symbols</span>',
        '<span class="ln">7</span><span class="nm">01a420</span>  <span class="fn">nativeDiagnosticsJson</span>',
        '<span class="ln">8</span><span class="nm">01a8c0</span>  <span class="fn">nativeSha256File</span>',
        '<span class="ln">9</span><span class="nm">01b110</span>  <span class="fn">nativeInspectArchiveEntries</span>',
        '<span class="ln">10</span><span class="nm">01b9a0</span>  <span class="fn">nativeInspectDexHeader</span>',
        '<span class="ln">11</span><span class="nm">01c040</span>  <span class="fn">nativeInspectAxmlHeader</span>'
      ]
    }
  };

  const mtItems = document.querySelectorAll(".mt-item");
  const mockupTabName = document.getElementById("mockupTabName");
  const mockupTabTag = document.getElementById("mockupTabTag");
  const mockupCode = document.getElementById("mockupCode");

  mtItems.forEach((btn) => {
    btn.addEventListener("click", () => {
      const key = btn.getAttribute("data-sample");
      const sample = key ? samples[key] : null;
      if (!sample || !mockupTabName || !mockupTabTag || !mockupCode) return;
      mtItems.forEach((b) => b.classList.toggle("active", b === btn));
      mockupTabName.textContent = sample.tab;
      mockupTabTag.textContent = sample.tag;
      mockupCode.innerHTML = "<code>" + sample.lines.join("\n") + "</code>";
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
      }, 1500);
    } catch (_) {
      copyBuildBtn.textContent = "Copy manually";
    }
  });

  // Floating scroll-to-top button visibility
  window.addEventListener("scroll", () => {
    if (!scrollToTop) return;
    scrollToTop.classList.toggle("visible", window.scrollY > 360);
  }, { passive: true });
})();

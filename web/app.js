let config = { host: "127.0.0.1", localhost: "127.0.0.1", webPort: 8080 };
let problems = [];
let submissions = [];
let selectedProblem = null;
let activeProto = "ALL";
let searchQuery = "";
let examState = { active: false, finished: false, problems: [], remainingSeconds: 0, score: 0, total: 5 };
let studentAcceptedSet = new Set();
let studentStreakMap = {};
let examTimerInterval = null;
let subViewMode = "GROUPED"; // GROUPED | FLAT
const expandedKeys = new Set();

const studentInput = document.getElementById("studentCodeInput");
const serverIpSelect = document.getElementById("serverIpSelect");
const searchInput = document.getElementById("searchInput");
const problemListEl = document.getElementById("problemList");
const submissionsBody = document.getElementById("submissionsBody");
const filterCurrentCb = document.getElementById("filterCurrentProblem");
const filterMyStudentCb = document.getElementById("filterMyStudent");

function getStudentCode() {
  return (studentInput.value || "B21DCCN001").trim();
}

function getServerIp() {
  return (serverIpSelect.value || config.expectedServerIp || "127.0.0.1").trim();
}

async function loadStudentState() {
  const res = await fetch(`/api/student-state?studentCode=${encodeURIComponent(getStudentCode())}`);
  const data = await res.json();
  studentAcceptedSet = new Set((data.acceptedQCodes || []).map((q) => q.toUpperCase()));
  studentStreakMap = data.streaks || {};
  examState = data.exam || { active: false, finished: false, problems: [], remainingSeconds: 0, score: 0, total: 5 };
  updateExamUI();
  renderProblemList();
}

async function syncSessionToServer(notify = false) {
  const sc = getStudentCode();
  const ip = getServerIp();
  localStorage.setItem("ltm_student_code", sc);
  localStorage.setItem("ltm_server_ip", ip);
  await fetch("/api/session", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ studentCode: sc, serverIp: ip })
  });
  document.getElementById("pHost").textContent = ip;
  if (selectedProblem) {
    document.getElementById("pEndpoint").textContent = selectedProblem.endpoint.replace("localhost", ip);
    renderGuideCode(selectedProblem);
  }
  await loadStudentState();
  renderSubmissions();
  if (notify) showToast(`Đã nạp lịch sử cho ${sc} (${studentAcceptedSet.size} bài AC)`);
}

function showToast(msg) {
  const t = document.getElementById("toast");
  t.textContent = msg;
  t.classList.add("show");
  setTimeout(() => t.classList.remove("show"), 1500);
}

async function copyText(text) {
  if (navigator.clipboard && window.isSecureContext) {
    try {
      await navigator.clipboard.writeText(text);
      return true;
    } catch (_) {}
  }
  const ta = document.createElement("textarea");
  ta.value = text;
  ta.setAttribute("readonly", "");
  ta.style.position = "fixed";
  ta.style.top = "-9999px";
  ta.style.left = "-9999px";
  document.body.appendChild(ta);
  ta.focus();
  ta.select();
  ta.setSelectionRange(0, text.length);
  let ok = false;
  try {
    ok = document.execCommand("copy");
  } catch (_) {}
  document.body.removeChild(ta);
  return ok;
}

async function init() {
  const [cfgRes, probRes, subRes] = await Promise.all([
    fetch("/api/config"),
    fetch("/api/problems"),
    fetch("/api/submissions")
  ]);
  config = await cfgRes.json();
  problems = await probRes.json();
  submissions = await subRes.json();

  const browserHost = window.location.hostname === "localhost" ? "127.0.0.1" : window.location.hostname;
  const ips = Array.from(new Set([browserHost, config.host, "127.0.0.1"].filter(Boolean)));
  serverIpSelect.innerHTML = ips.map((ip) => `<option value="${ip}">${ip}</option>`).join("");

  const savedStudent = localStorage.getItem("ltm_student_code") || "B21DCCN001";
  studentInput.value = savedStudent;
  serverIpSelect.value = ips.includes(browserHost) ? browserHost : (config.host || "127.0.0.1");

  await syncSessionToServer(false);
  await refreshExamState();

  document.getElementById("totalCount").textContent = `${problems.length} bài tập`;
  document.getElementById("pHost").textContent = getServerIp();

  updateExamUI();
  renderProblemList();
  if (examState.active && examState.problems && examState.problems.length > 0) {
    selectProblem(examState.problems[0]);
  } else if (problems.length > 0) {
    selectProblem(problems[0]);
  }
  renderSubmissions();
  connectSSE();
  bindEvents();
}

function bindEvents() {
  document.getElementById("btnSaveSession").addEventListener("click", () => syncSessionToServer(true));
  studentInput.addEventListener("keydown", (e) => {
    if (e.key === "Enter") syncSessionToServer(true);
  });
  serverIpSelect.addEventListener("change", () => syncSessionToServer(true));

  document.getElementById("btnStartExam").addEventListener("click", startNewExam);
  document.getElementById("btnNewExam").addEventListener("click", startNewExam);
  document.getElementById("btnFinishExam").addEventListener("click", finishExam);
  document.getElementById("btnExitExam").addEventListener("click", exitExam);

  const sidebar = document.getElementById("sidebar");
  const backdrop = document.getElementById("sidebarBackdrop");
  const closeSidebar = () => {
    sidebar.classList.remove("open");
    backdrop.classList.remove("open");
  };
  document.getElementById("btnSidebarToggle").addEventListener("click", () => {
    sidebar.classList.toggle("open");
    backdrop.classList.toggle("open");
  });
  document.getElementById("btnSidebarClose").addEventListener("click", closeSidebar);
  backdrop.addEventListener("click", closeSidebar);

  searchInput.addEventListener("input", (e) => {
    searchQuery = e.target.value.trim().toLowerCase();
    renderProblemList();
  });

  document.querySelectorAll("#protocolTabs .tab").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.querySelectorAll("#protocolTabs .tab").forEach((b) => b.classList.remove("active"));
      btn.classList.add("active");
      activeProto = btn.dataset.proto;
      renderProblemList();
    });
  });

  document.querySelectorAll(".copy-btn[data-copy]").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const targetId = btn.dataset.copy;
      const el = document.getElementById(targetId);
      if (!el) return;
      const text = el.textContent || "";
      const ok = await copyText(text);
      if (ok) {
        const preview = text.length > 40 ? text.slice(0, 40) + "..." : text;
        showToast("Đã sao chép: " + preview);
      } else {
        showToast("Không thể tự động sao chép, hãy bôi đen và Ctrl+C");
      }
    });
  });

  document.getElementById("btnToggleGuide").addEventListener("click", () => {
    document.getElementById("guideDrawer").classList.toggle("hidden");
  });

  document.getElementById("btnToggleModel").addEventListener("click", () => {
    document.getElementById("modelDrawer").classList.toggle("hidden");
  });

  filterCurrentCb.addEventListener("change", renderSubmissions);
  filterMyStudentCb.addEventListener("change", renderSubmissions);

  const btnGrouped = document.getElementById("btnViewGrouped");
  const btnFlat = document.getElementById("btnViewFlat");
  btnGrouped.addEventListener("click", () => {
    subViewMode = "GROUPED";
    btnGrouped.classList.add("active");
    btnFlat.classList.remove("active");
    renderSubmissions();
  });
  btnFlat.addEventListener("click", () => {
    subViewMode = "FLAT";
    btnFlat.classList.add("active");
    btnGrouped.classList.remove("active");
    renderSubmissions();
  });

  document.getElementById("btnClearLogs").addEventListener("click", async () => {
    const sc = getStudentCode();
    await fetch(`/api/submissions?studentCode=${encodeURIComponent(sc)}`, { method: "DELETE" });
    submissions = submissions.filter((s) => (s.studentCode || "").trim().toUpperCase() !== sc.toUpperCase());
    renderSubmissions();
    renderProblemList();
    showToast(`Đã xóa log hiển thị của ${sc} (giữ nguyên các bài đã AC)`);
  });
}

function connectSSE() {
  const es = new EventSource("/api/events");
  const statusEl = document.getElementById("sseStatus");
  const textEl = document.getElementById("sseStatusText");

  es.onopen = () => {
    statusEl.classList.add("connected");
    textEl.textContent = "Server sẵn sàng (Live)";
  };
  es.onmessage = (evt) => {
    const rec = JSON.parse(evt.data);
    submissions.unshift(rec);
    renderSubmissions();
    if ((rec.studentCode || "").trim().toUpperCase() === getStudentCode().toUpperCase()) {
      loadStudentState();
    }
  };
  es.onerror = () => {
    statusEl.classList.remove("connected");
    textEl.textContent = "Mất kết nối, đang thử lại...";
  };
}

function getStreakMap() {
  const map = new Map();
  for (const qc of studentAcceptedSet) {
    map.set(qc.toUpperCase(), { streak: 3, accepted: true });
  }
  for (const [qc, st] of Object.entries(studentStreakMap)) {
    const k = qc.toUpperCase();
    const cur = map.get(k) || { streak: 0, accepted: false };
    map.set(k, { streak: st, accepted: cur.accepted || st >= 3 });
  }
  return map;
}

async function startNewExam() {
  await syncSessionToServer(false);
  const res = await fetch("/api/exam/start", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ studentCode: getStudentCode(), serverIp: getServerIp() })
  });
  examState = await res.json();
  updateExamUI();
  renderProblemList();
  if (examState.problems && examState.problems.length > 0) {
    selectProblem(examState.problems[0]);
  }
  showToast("Đã tạo đề ngẫu nhiên 60 phút gồm 5 câu");
}

async function finishExam() {
  const res = await fetch("/api/exam/finish", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ studentCode: getStudentCode() })
  });
  examState = await res.json();
  updateExamUI();
  renderProblemList();
  showToast(`Đã kết thúc đề thi: ${examState.score}/${examState.total} câu AC`);
}

async function exitExam() {
  const res = await fetch("/api/exam/exit", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ studentCode: getStudentCode() })
  });
  examState = await res.json();
  updateExamUI();
  renderProblemList();
  if (problems.length > 0) selectProblem(problems[0]);
  showToast("Đã thoát chế độ thi thử");
}

async function refreshExamState() {
  const res = await fetch(`/api/exam?studentCode=${encodeURIComponent(getStudentCode())}`);
  examState = await res.json();
  updateExamUI();
  renderProblemList();
}

function updateExamUI() {
  const bar = document.getElementById("examBar");
  const sidebarControls = document.querySelector(".sidebar-controls");
  if (!examState || !examState.active) {
    bar.classList.add("hidden");
    sidebarControls.classList.remove("hidden");
    if (examTimerInterval) {
      clearInterval(examTimerInterval);
      examTimerInterval = null;
    }
    return;
  }

  bar.classList.remove("hidden");
  sidebarControls.classList.add("hidden");
  document.getElementById("examScore").textContent = `Đạt: ${examState.score}/${examState.total} AC`;

  const statusText = document.getElementById("examStatusText");
  const finishBtn = document.getElementById("btnFinishExam");
  if (examState.finished) {
    statusText.textContent = `Đã kết thúc (${examState.studentCode})`;
    finishBtn.classList.add("hidden");
  } else {
    statusText.textContent = `Thí sinh: ${examState.studentCode}`;
    finishBtn.classList.remove("hidden");
  }

  renderCountdown();
  if (examTimerInterval) clearInterval(examTimerInterval);
  if (!examState.finished) {
    examTimerInterval = setInterval(() => {
      if (examState.remainingSeconds > 0) {
        examState.remainingSeconds--;
        renderCountdown();
      } else {
        clearInterval(examTimerInterval);
        examTimerInterval = null;
        refreshExamState();
      }
    }, 1000);
  }
}

function renderCountdown() {
  const el = document.getElementById("examTimer");
  const sec = Math.max(0, examState.remainingSeconds || 0);
  el.classList.remove("warn", "danger");
  if (examState.finished || sec === 0) {
    el.textContent = examState.finished && sec > 0 ? formatMMSS(sec) : "00:00";
    el.classList.add("danger");
    return;
  }
  el.textContent = formatMMSS(sec);
  if (sec <= 180) el.classList.add("danger");
  else if (sec <= 600) el.classList.add("warn");
}

function formatMMSS(totalSec) {
  const m = Math.floor(totalSec / 60);
  const s = totalSec % 60;
  return `${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
}

function renderProblemList() {
  problemListEl.innerHTML = "";

  if (examState && examState.active && examState.problems && examState.problems.length > 0) {
    const h = document.createElement("div");
    h.className = "cat-header";
    h.textContent = `ĐỀ THI LUYỆN TẬP (${examState.problems.length} CÂU)`;
    problemListEl.appendChild(h);

    for (const p of examState.problems) {
      let badgeHtml = "";
      if (p.examAccepted) badgeHtml = '<span class="pass-tag">AC 3/3</span>';
      else if (p.examStreak > 0) badgeHtml = `<span class="streak-tag">${p.examStreak}/3</span>`;

      const div = document.createElement("div");
      div.className = "problem-item" + (selectedProblem && selectedProblem.id === p.id ? " active" : "");
      div.innerHTML = `
        <div class="problem-item-main">
          <div class="problem-item-title">Bài ${p.examOrder}: [${p.protocol}] ${escapeHtml(p.title)}</div>
          <div class="problem-item-sub">${p.qCode} &middot; ${p.category} (${p.port})</div>
        </div>
        ${badgeHtml}
      `;
      div.addEventListener("click", () => selectProblem(p));
      problemListEl.appendChild(div);
    }
    return;
  }

  const streakMap = getStreakMap();
  const filtered = problems.filter((p) => {
    if (activeProto !== "ALL" && p.protocol !== activeProto) return false;
    if (searchQuery) {
      const hay = `${p.title} ${p.qCode} ${p.category} ${p.id}`.toLowerCase();
      if (!hay.includes(searchQuery)) return false;
    }
    return true;
  });

  const groups = new Map();
  for (const p of filtered) {
    if (!groups.has(p.category)) groups.set(p.category, []);
    groups.get(p.category).push(p);
  }

  for (const [cat, items] of groups.entries()) {
    const h = document.createElement("div");
    h.className = "cat-header";
    h.textContent = `${cat} (${items.length})`;
    problemListEl.appendChild(h);

    for (const p of items) {
      const info = streakMap.get(p.qCode.toUpperCase());
      let badgeHtml = "";
      if (info && info.accepted) badgeHtml = '<span class="pass-tag">AC 3/3</span>';
      else if (info && info.streak > 0) badgeHtml = `<span class="streak-tag">${info.streak}/3</span>`;

      const div = document.createElement("div");
      div.className = "problem-item" + (selectedProblem && selectedProblem.id === p.id ? " active" : "");
      div.innerHTML = `
        <div class="problem-item-main">
          <div class="problem-item-title">Câu ${p.qNum}: ${escapeHtml(p.title)}</div>
          <div class="problem-item-sub">${p.qCode} &middot; ${p.protocol}:${p.port}</div>
        </div>
        ${badgeHtml}
      `;
      div.addEventListener("click", () => selectProblem(p));
      problemListEl.appendChild(div);
    }
  }
}

async function selectProblem(p) {
  selectedProblem = p;
  document.getElementById("sidebar").classList.remove("open");
  document.getElementById("sidebarBackdrop").classList.remove("open");
  document.getElementById("pCategory").textContent = p.category;
  document.getElementById("pQCode").textContent = p.qCode;
  document.getElementById("pHost").textContent = getServerIp();
  document.getElementById("pEndpoint").textContent = p.endpoint.replace("localhost", getServerIp());
  document.getElementById("pTitle").textContent = `Câu ${p.qNum}: ${p.title}`;
  document.getElementById("pDescription").innerHTML = formatDescription(p.description);

  renderGuideCode(p);
  document.getElementById("modelDrawer").classList.add("hidden");
  const modelBtn = document.getElementById("btnToggleModel");

  const res = await fetch(`/api/model?id=${encodeURIComponent(p.id)}`);
  const data = await res.json();
  if (data.code && data.code.trim().length > 0) {
    modelBtn.classList.remove("hidden");
    document.getElementById("modelCode").textContent = data.code;
  } else {
    modelBtn.classList.add("hidden");
    document.getElementById("modelCode").textContent = "";
  }

  renderProblemList();
  if (filterCurrentCb.checked) renderSubmissions();
}

function formatDescription(text) {
  let html = escapeHtml(text || "");
  html = html.replace(/("studentCode;qCode"|";studentCode;qCode"|studentCode;qCode)/g, "<code>$1</code>");
  html = html.replace(/(Ví dụ:)/g, "<strong>$1</strong>");
  return html;
}

function renderGuideCode(p) {
  const sc = getStudentCode();
  const qc = p.qCode;
  const host = getServerIp();
  let code = "";

  if (p.catCode === "TCP_BYTE") {
    code = `Socket socket = new Socket("${host}", ${p.port});
InputStream is = socket.getInputStream();
OutputStream os = socket.getOutputStream();

os.write("${sc};${qc}".getBytes());
os.flush();

byte[] buf = new byte[4096];
int len = is.read(buf);
String data = new String(buf, 0, len).trim();
// TODO: Xu ly data -> result
os.write(result.getBytes());
os.flush();
socket.close();`;
  } else if (p.catCode === "TCP_DATA") {
    code = `Socket socket = new Socket("${host}", ${p.port});
DataInputStream dis = new DataInputStream(socket.getInputStream());
DataOutputStream dos = new DataOutputStream(socket.getOutputStream());

dos.writeUTF("${sc};${qc}");
dos.flush();
// TODO: Doc du lieu bang dis.readInt() / dis.readUTF() va gui ket qua bang dos.write...
socket.close();`;
  } else if (p.catCode === "TCP_CHAR") {
    code = `Socket socket = new Socket("${host}", ${p.port});
BufferedReader br = new BufferedReader(new InputStreamReader(socket.getInputStream()));
BufferedWriter bw = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream()));

bw.write("${sc};${qc}");
bw.newLine();
bw.flush();

String data = br.readLine();
// TODO: Xu ly data -> result
bw.write(result);
bw.newLine();
bw.flush();
socket.close();`;
  } else if (p.catCode === "TCP_OBJECT") {
    code = `Socket socket = new Socket("${host}", ${p.port});
ObjectOutputStream oos = new ObjectOutputStream(socket.getOutputStream());
ObjectInputStream ois = new ObjectInputStream(socket.getInputStream());

oos.writeObject("${sc};${qc}");
oos.flush();

Object obj = ois.readObject();
// TODO: Ep kieu va xu ly doi tuong trong package TCP
oos.writeObject(obj);
oos.flush();
socket.close();`;
  } else if (p.catCode === "UDP_DATA" || p.catCode === "UDP_CHAR") {
    code = `DatagramSocket socket = new DatagramSocket();
InetAddress addr = InetAddress.getByName("${host}");

byte[] req = ";${sc};${qc}".getBytes();
socket.send(new DatagramPacket(req, req.length, addr, ${p.port}));

byte[] buf = new byte[8192];
DatagramPacket resp = new DatagramPacket(buf, buf.length);
socket.receive(resp);
String msg = new String(resp.getData(), 0, resp.getLength()).trim();
// TODO: Tach requestId;data va gui lai requestId;answer
byte[] ans = (requestId + ";" + answer).getBytes();
socket.send(new DatagramPacket(ans, ans.length, addr, ${p.port}));
socket.close();`;
  } else if (p.catCode === "UDP_OBJECT") {
    code = `DatagramSocket socket = new DatagramSocket();
InetAddress addr = InetAddress.getByName("${host}");

byte[] req = ";${sc};${qc}".getBytes();
socket.send(new DatagramPacket(req, req.length, addr, ${p.port}));

byte[] buf = new byte[16384];
DatagramPacket resp = new DatagramPacket(buf, buf.length);
socket.receive(resp);
String requestId = new String(resp.getData(), 0, 8);
ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(resp.getData(), 8, resp.getLength() - 8));
Object obj = ois.readObject();
// TODO: Xu ly obj trong package UDP, dong goi lai 8 byte requestId + serialized obj va gui lai
socket.close();`;
  } else if (p.protocol === "RMI") {
    const svc = p.endpoint.split("/").pop();
    code = `Registry rg = LocateRegistry.getRegistry("${host}", 1099);
// Ep kieu sang interface tuong ung trong package RMI (ByteService / DataService / CharacterService / ObjectService)
Object svc = rg.lookup("${svc}");
// Goi request*( "${sc}", "${qc}" ) va submit*( "${sc}", "${qc}", result );`;
  } else {
    code = `// SOAP Web Service WSDL: ${p.endpoint}
// Dung wsimport hoac gui HTTP POST SOAP 1.1 toi: ${p.endpoint.replace("?wsdl", "")}
// Tham so: studentCode="${sc}", qCode="${qc}"`;
  }

  document.getElementById("guideCode").textContent = code;
}

function groupAttemptsIntoRuns(itemsDesc) {
  // itemsDesc is newest-first; walk oldest -> newest to group consecutive rounds of one run
  const asc = [...itemsDesc].reverse();
  const runs = [];
  let cur = [];
  for (const item of asc) {
    cur.push(item);
    if (item.status !== "PASS" || item.accepted || (item.streak || 0) >= 3) {
      runs.push(cur);
      cur = [];
    }
  }
  if (cur.length > 0) runs.push(cur);
  // Return newest run first, with rounds inside each run in order STANDARD -> EDGE -> STRESS
  return runs.reverse();
}

function toggleExpandKey(key) {
  if (expandedKeys.has(key)) expandedKeys.delete(key);
  else expandedKeys.add(key);
  renderSubmissions();
}

function renderSubmissions() {
  const headEl = document.getElementById("submissionsHead");
  const activeSc = getStudentCode().toUpperCase();
  const list = submissions.filter((s) => {
    if (filterMyStudentCb && filterMyStudentCb.checked) {
      if ((s.studentCode || "").trim().toUpperCase() !== activeSc) return false;
    }
    if (filterCurrentCb.checked && selectedProblem) {
      if ((s.qCode || "").toUpperCase() !== selectedProblem.qCode.toUpperCase()) return false;
    }
    return true;
  });

  if (subViewMode === "GROUPED") {
    headEl.innerHTML = `
      <tr>
        <th>Thời gian</th>
        <th>Mã SV</th>
        <th>Bài tập (qCode)</th>
        <th>Giao thức</th>
        <th>Kết quả &amp; 3 vòng</th>
        <th>Số lượt</th>
        <th>Chi tiết</th>
      </tr>
    `;

    // Group by studentCode + qCode (newest first)
    const groups = new Map();
    for (const s of list) {
      const k = `${(s.studentCode || "").toUpperCase()}|${(s.qCode || "").toUpperCase()}`;
      if (!groups.has(k)) groups.set(k, []);
      groups.get(k).push(s);
    }

    document.getElementById("subCount").textContent = `${groups.size} bài (${list.length} lượt)`;

    if (groups.size === 0) {
      submissionsBody.innerHTML = `<tr><td colspan="7" class="empty-row">Chưa có lượt nộp bài nào. Hãy chạy chương trình Client từ IDE cá nhân để kết nối tới Server.</td></tr>`;
      return;
    }

    const rows = [];
    for (const [k, items] of groups.entries()) {
      const latest = items[0];
      const runs = groupAttemptsIntoRuns(items);
      const isAc = items.some((x) => x.accepted) || (
        (latest.studentCode || "").toUpperCase() === activeSc &&
        studentAcceptedSet.has((latest.qCode || "").toUpperCase())
      );
      const streak = isAc ? 3 : (latest.streak || 0);
      const isOpen = expandedKeys.has(k);

      const badgeStatus = isAc ? "PASS" : latest.status;
      const badgeLabel = isAc ? "AC 3/3" : `${latest.status} (${streak}/3)`;

      rows.push(`
        <tr class="group-row" data-key="${escapeHtml(k)}">
          <td>${escapeHtml(latest.timestamp)}</td>
          <td><code>${escapeHtml(latest.studentCode)}</code></td>
          <td>
            <div>${escapeHtml(latest.problemTitle || latest.problemId || "-")}</div>
            <div style="font-size:11px;color:#94a3b8;"><code>${escapeHtml(latest.qCode)}</code></div>
          </td>
          <td>${escapeHtml(latest.protocol)}</td>
          <td>
            <div class="round-pills">
              <span class="status-badge status-${escapeHtml(badgeStatus)}">${escapeHtml(badgeLabel)}</span>
              <span class="round-dot ${streak >= 1 ? "done" : ""}">STD</span>
              <span class="round-dot ${streak >= 2 ? "done" : ""}">EDGE</span>
              <span class="round-dot ${streak >= 3 ? "done" : ""}">STRESS</span>
            </div>
          </td>
          <td>${runs.length} lần</td>
          <td><button class="copy-btn" type="button">${isOpen ? "Thu gọn" : "Xem"}</button></td>
        </tr>
      `);

      if (isOpen) {
        const detailHtml = runs.map((run, idx) => {
          const runNum = runs.length - idx;
          const lastRound = run[run.length - 1];
          const runAc = lastRound.accepted || (lastRound.status === "PASS" && (lastRound.streak || 0) >= 3);
          const runStatus = runAc ? "PASS" : lastRound.status;
          const runLabel = runAc ? "AC 3/3" : (lastRound.status === "PASS" ? `Đang chạy (${run.length}/3)` : lastRound.status);
          const totalMs = run.reduce((acc, r) => acc + (r.durationMs || 0), 0);
          const rk = `run:${k}:${runNum}`;
          const runOpen = expandedKeys.has(rk);

          const pillFor = (profName, shortName) => {
            const found = run.find((r) => (r.testProfile || "STANDARD") === profName);
            if (!found) return `<span class="round-dot">${shortName}</span>`;
            const cls = found.status === "PASS" ? "done" : "fail";
            return `<span class="round-dot ${cls}">${shortName}</span>`;
          };

          const roundsHtml = runOpen ? `
            <div class="run-rounds">
              ${run.map((s) => {
                const prof = s.testProfile || "STANDARD";
                return `
                  <div class="round-subitem">
                    <div class="attempt-head">
                      <span class="profile-badge profile-${escapeHtml(prof)}">${escapeHtml(prof)}</span>
                      <span class="status-badge status-${escapeHtml(s.status)}">${escapeHtml(s.status)}</span>
                      <span>${s.durationMs} ms</span>
                      <span class="attempt-msg">${escapeHtml(s.message)}</span>
                    </div>
                    <div class="tc-detail">
                      ${s.sentData ? `<div><span class="lbl">Server gửi:</span> ${escapeHtml(s.sentData)}</div>` : ""}
                      ${s.expectedData ? `<div><span class="lbl">Kỳ vọng:</span> ${escapeHtml(s.expectedData)}</div>` : ""}
                      ${s.receivedData ? `<div><span class="lbl">Client gửi:</span> ${escapeHtml(s.receivedData)}</div>` : ""}
                    </div>
                  </div>
                `;
              }).join("")}
            </div>
          ` : "";

          return `
            <div class="run-card">
              <div class="run-summary" data-run-key="${escapeHtml(rk)}">
                <div class="run-summary-left">
                  <strong>Lần #${runNum}</strong>
                  <span>${escapeHtml(lastRound.timestamp)}</span>
                  <span class="status-badge status-${escapeHtml(runStatus)}">${escapeHtml(runLabel)}</span>
                  <div class="round-pills">
                    ${pillFor("STANDARD", "STD")}
                    ${pillFor("EDGE", "EDGE")}
                    ${pillFor("STRESS", "STRESS")}
                  </div>
                </div>
                <div class="run-summary-right">
                  <span>${run.length} vòng &middot; ${totalMs} ms</span>
                  <button class="copy-btn" type="button">${runOpen ? "Ẩn vòng" : "Chi tiết vòng"}</button>
                </div>
              </div>
              ${roundsHtml}
            </div>
          `;
        }).join("");
        rows.push(`<tr class="detail-row"><td colspan="7"><div class="attempt-list">${detailHtml}</div></td></tr>`);
      }
    }

    submissionsBody.innerHTML = rows.join("");
    submissionsBody.querySelectorAll(".group-row").forEach((tr) => {
      tr.addEventListener("click", () => toggleExpandKey(tr.dataset.key));
    });
    submissionsBody.querySelectorAll(".run-summary").forEach((el) => {
      el.addEventListener("click", (e) => {
        e.stopPropagation();
        toggleExpandKey(el.dataset.runKey);
      });
    });
    return;
  }

  // FLAT mode (compact 1-line per attempt, click to expand test case details)
  headEl.innerHTML = `
    <tr>
      <th>#</th>
      <th>Thời gian</th>
      <th>Mã SV</th>
      <th>Mã câu hỏi</th>
      <th>Vòng</th>
      <th>Trạng thái</th>
      <th>Thời gian XL</th>
      <th>Ghi chú</th>
    </tr>
  `;
  document.getElementById("subCount").textContent = `${list.length} lượt`;

  if (list.length === 0) {
    submissionsBody.innerHTML = `<tr><td colspan="8" class="empty-row">Chưa có lượt nộp bài nào.</td></tr>`;
    return;
  }

  const rows = [];
  for (const s of list) {
    const prof = s.testProfile || "STANDARD";
    const fk = `flat:${s.id}`;
    const isOpen = expandedKeys.has(fk);
    rows.push(`
      <tr class="group-row" data-key="${fk}">
        <td>${s.id}</td>
        <td>${escapeHtml(s.timestamp)}</td>
        <td><code>${escapeHtml(s.studentCode)}</code></td>
        <td><code>${escapeHtml(s.qCode)}</code></td>
        <td><span class="profile-badge profile-${escapeHtml(prof)}">${escapeHtml(prof)}</span></td>
        <td><span class="status-badge status-${escapeHtml(s.status)}">${escapeHtml(s.status)}</span></td>
        <td>${s.durationMs} ms</td>
        <td>${escapeHtml(s.message)}</td>
      </tr>
    `);
    if (isOpen) {
      rows.push(`
        <tr class="detail-row">
          <td colspan="8">
            <div class="tc-detail">
              ${s.sentData ? `<div><span class="lbl">Server gửi:</span> ${escapeHtml(s.sentData)}</div>` : ""}
              ${s.expectedData ? `<div><span class="lbl">Kỳ vọng:</span> ${escapeHtml(s.expectedData)}</div>` : ""}
              ${s.receivedData ? `<div><span class="lbl">Client gửi:</span> ${escapeHtml(s.receivedData)}</div>` : ""}
            </div>
          </td>
        </tr>
      `);
    }
  }
  submissionsBody.innerHTML = rows.join("");
  submissionsBody.querySelectorAll(".group-row").forEach((tr) => {
    tr.addEventListener("click", () => toggleExpandKey(tr.dataset.key));
  });
}

function escapeHtml(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;");
}

init();

// demo-bodeul-signup 전용 가상 메일함. Firebase 배포 대상이 아니다.
const { createServer } = require("node:http");
const { randomInt, randomUUID } = require("node:crypto");
const { createInterface } = require("node:readline");

const host = "127.0.0.1";
const emulator = "http://127.0.0.1:9909";
const inbox = emulator + "/emulator/v1/projects/demo-bodeul-signup/oobCodes";
const send = emulator + "/identitytoolkit.googleapis.com/v1/accounts:sendOobCode?key=demo-bodeul-signup";
const testAddress = /^[a-z0-9._+-]{1,64}@example\.invalid$/;
const requestOptions = () => ({ redirect: "error", signal: AbortSignal.timeout(4000) });

async function issueAction(email) {
  async function actions() {
    const response = await fetch(inbox, requestOptions());
    if (!response.ok) throw new Error("로컬 메일함 조회 실패");
    const { oobCodes } = await response.json();
    return (oobCodes || []).filter(item => item.email === email && item.requestType === "PASSWORD_RESET")
      .map(item => item.oobCode);
  }
  const before = new Set(await actions());
  const sent = await fetch(send, {
    ...requestOptions(), method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ requestType: "PASSWORD_RESET", email }),
  });
  if (!sent.ok) throw new Error("로컬 재설정 요청 실패");
  const added = (await actions()).filter(code => code && !before.has(code));
  if (added.length !== 1) throw new Error("새 로컬 재설정 메일을 확인할 수 없음");
  return added[0];
}

function mailbox(issue = issueAction, now = Date.now) {
  const pending = new Map();
  function find(email) {
    const item = pending.get(email);
    if (item && !item.loading && now() >= item.expires) pending.delete(email);
    return pending.get(email);
  }
  return {
    read(email) { return find(email)?.digits; },
    async request(email) {
      if (!testAddress.test(email)) return { error: "address" };
      for (const key of pending.keys()) find(key);
      const prior = find(email);
      if (prior?.loading || prior?.retryAt > now() || pending.size >= 100) return { error: "limited" };
      const entry = { loading: true };
      pending.set(email, entry);
      try {
        const action = await issue(email);
        let digits;
        do { digits = String(randomInt(1000000)).padStart(6, "0"); } while (digits === prior?.digits);
        const session = randomUUID();
        pending.set(email, { digits, action, session, attempts: 0,
          expires: now() + 180000, retryAt: now() + 30000 });
        return { session };
      } catch {
        pending.delete(email);
        return { error: "unavailable" };
      }
    },
    verify(email, session, code) {
      const item = find(email);
      if (!item || item.loading || item.session !== session) return { error: "expired" };
      if (item.digits !== code) {
        if (++item.attempts < 5) return { error: "wrong" };
        pending.delete(email);
        return { error: "expired" };
      }
      pending.delete(email);
      return { action: item.action };
    },
  };
}

function mailboxServer(box, testing = false) {
  // 테스트용 읽기는 실행 시에만 등록한다. 요청 내용으로 검수 모드를 선택할 수 없다.
  const routes = new Map([
    ["/request", ({ email }) => box.request(email)],
    ["/verify", ({ email, session, code }) => box.verify(email, session, code)],
  ]);
  if (testing === true) routes.set("/test-inbox", ({ email }) => ({ digits: box.read(email) }));
  return createServer(async (req, res) => {
    res.setHeader("Cache-Control", "no-store");
    res.setHeader("Content-Type", "application/json");
    if (req.method !== "POST" || req.headers.host !== host + ":9910" || req.headers.origin
        || req.headers["content-type"]?.split(";")[0] !== "application/json") {
      return res.writeHead(403).end();
    }
    const handle = routes.get(req.url);
    if (!handle) return res.writeHead(404).end();
    try {
      let payload = "";
      for await (const chunk of req) {
        payload += chunk;
        if (payload.length > 1024) return res.writeHead(413).end();
      }
      const input = JSON.parse(payload);
      if (typeof input.email !== "string" || !testAddress.test(input.email)) return res.writeHead(400).end();
      const result = await handle(input);
      res.end(JSON.stringify(result));
    } catch {
      res.writeHead(400).end();
    }
  });
}

if (require.main === module) {
  const box = mailbox();
  const testing = process.argv[2] === "--instrumentation";
  mailboxServer(box, testing).listen(9910, host);
  // 실제 복구 링크와 사용자 주소는 기록하지 않는다. 가상 코드도 수동 확인 때만 표시한다.
  if (!testing && process.stdin.isTTY && process.stdout.isTTY) {
    const terminal = createInterface({ input: process.stdin, output: process.stdout });
    terminal.setPrompt("가상 메일 주소(@example.invalid): ");
    terminal.prompt();
    terminal.on("line", input => {
      process.stdout.write((box.read(input.trim().toLowerCase()) || "유효한 가상 메일이 없습니다.") + "\n");
      terminal.prompt();
    });
  }
}
module.exports = { mailbox, mailboxServer };

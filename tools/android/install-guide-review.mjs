import {spawn, spawnSync} from "node:child_process";
import {createHash, randomUUID} from "node:crypto";
import {once} from "node:events";
import {createReadStream, mkdtempSync, rmdirSync, unlinkSync} from "node:fs";
import {tmpdir} from "node:os";
import {join, resolve} from "node:path";
import {pipeline} from "node:stream/promises";

const [source, device, ...extra] = process.argv.slice(2);
if (!source || !["--usb", "--emulator"].includes(device) || extra.length) {
  console.error("사용법: node tools/android/install-guide-review.mjs <두 영상이 있는 폴더> --usb 또는 --emulator");
  process.exit(1);
}

const target = device === "--usb" ? "-d" : "-e";
const base = "no_backup/route-review";
const draft = base + "/" + randomUUID();
const files = [
  ["병원로비신경과이동영상.mp4", "clinic.mp4", 58],
  ["지하철역_병원로비이동_영상.mp4", "entrance.mp4", 298],
];

function run(program, args) {
  const result = spawnSync(program, args, {
    stdio: ["ignore", "pipe", "pipe"], windowsHide: true, encoding: "utf8", timeout: 120000,
  });
  if (result.status !== 0) {
    throw new Error(program === "adb"
      ? "대상 기기 한 대, 디버그 앱 설치 여부와 저장 공간을 확인해 주세요."
      : program + " 실행 또는 미디어 처리에 실패했습니다. 도구와 원본 파일을 확인해 주세요.");
  }
  return result.stdout.trim();
}

function local(...args) {
  return run("adb", [target, "shell", "-T", "run-as", "com.example.bodeul", ...args]);
}

// Windows adb의 표준 입력에서 바이너리가 잘릴 수 있어 문자 스트림으로만 전달한다.
// 원격 경로는 임의 생성한 폴더명과 위의 고정 파일명으로만 구성한다.
async function transfer(file, path) {
  const child = spawn("adb", [target, "shell", "-T", "run-as", "com.example.bodeul", "sh", "-c",
    "'base64 -d > " + path + "'"], {stdio: ["pipe", "ignore", "ignore"], windowsHide: true, timeout: 120000});
  const [[status]] = await Promise.all([
    once(child, "close"), pipeline(createReadStream(file, {encoding: "base64"}), child.stdin),
  ]);
  if (status !== 0) throw new Error("개발 앱에 영상을 복사하지 못했습니다.");
}

async function install() {
  local("mkdir", "-p", base + "/v1");
  if (local("ls", "-A", base + "/v1")) {
    throw new Error("이미 설치된 검수본이 있어 덮어쓰지 않았습니다.");
  }
  const temp = mkdtempSync(join(tmpdir(), "bodeul-guide-"));
  let staging = false;
  try {
    local("mkdir", draft);
    staging = true;
    // run-as 셸의 기본 권한은 기기마다 달라서 전송 전에 앱 소유자로 제한한다.
    local("chmod", "700", draft);
    for (const [name, output, seconds] of files) {
      const original = resolve(source, name);
      const {streams: [stream]} = JSON.parse(run("ffprobe", ["-v", "error", "-select_streams", "v:0",
        "-show_entries", "stream=width,height,duration", "-of", "json", original]));
      if (stream?.width !== 1080 || stream.height !== 1920 || !(Math.abs(stream.duration - seconds) < 1)) {
        throw new Error("구간별 원본의 규격 또는 길이가 다릅니다. 두 파일을 확인해 주세요.");
      }
      const file = join(temp, output);
      // 재인코딩 없이 현장 음성, 파일 메타데이터, 챕터를 제외한다.
      run("ffmpeg", ["-nostdin", "-v", "error", "-n", "-i", original, "-map", "0:v:0", "-an",
        "-map_metadata", "-1", "-map_chapters", "-1", "-c:v", "copy", "-movflags", "+faststart", file]);
      const hash = createHash("sha256");
      for await (const chunk of createReadStream(file)) hash.update(chunk);
      const path = draft + "/" + output;
      await transfer(file, path);
      local("chmod", "600", path);
      if (local("sha256sum", path).split(" ")[0] !== hash.digest("hex")) {
        throw new Error("영상 복사 검증 실패: " + output);
      }
    }
    // 두 파일 모두 전송이 끝난 경우에만 검수 목록에 공개한다.
    local("rmdir", base + "/v1");
    local("mv", draft, base + "/v1");
    staging = false;
    console.log("개발 앱에 2개 구간을 설치하고 검증했습니다. 병원 입성 화면을 다시 열어 주세요.");
  } finally {
    for (const [, name] of files) {
      try { unlinkSync(join(temp, name)); } catch (error) { if (error.code !== "ENOENT") throw error; }
    }
    rmdirSync(temp);
    if (staging) {
      for (const [, name] of files) local("rm", "-f", draft + "/" + name);
      local("rmdir", draft);
    }
  }
}

install().catch(error => {
  console.error(error.message);
  process.exitCode = 1;
});

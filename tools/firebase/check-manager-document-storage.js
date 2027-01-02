#!/usr/bin/env node

const fs = require("fs");
const path = require("path");

const {
  createCliContext,
  deleteStorageObject,
  getStorageObject,
  listCollectionDocuments,
  listStorageObjects,
} = require("./lib/firebase-toolkit");

const CANONICAL_DOCUMENT_KEYS = ["license", "nursingLicense"];
const LEGACY_DOCUMENT_KEYS = ["idCard", "healthCertificate", "criminalRecord"];
const DOCUMENT_KEYS = [...CANONICAL_DOCUMENT_KEYS, ...LEGACY_DOCUMENT_KEYS];
const REQUIRED_ALIAS_KEYS = new Set(["idCard", "license", "criminalRecord"]);
const STORAGE_PREFIX = "manager-documents/";
const MAX_DOCUMENT_SIZE = 10 * 1024 * 1024;
const ALLOWED_CONTENT_TYPES = new Set(["image/jpeg", "image/png", "image/webp"]);

async function main() {
  const options = parseOptions(process.argv.slice(2));
  if (options.help) {
    printHelp();
    return;
  }

  const context = await createCliContext();
  const managerDocuments = await loadManagerDocuments(context);
  const references = collectReferences(managerDocuments);
  const policyChecks = analyzeManagerDocumentPolicy(managerDocuments);
  const objectChecks = await resolveStorageChecks(context, references);
  const storageObjects = await listStorageObjects(context, STORAGE_PREFIX);
  const orphanObjects = resolveOrphanObjects(storageObjects, references);

  const deletionDecision = resolveDeletionDecision(
      {
        managerDocuments,
        policyChecks,
        objectChecks,
        orphanObjects,
      },
      options,
  );

  let deletedOrphanCount = 0;
  if (deletionDecision.shouldDelete) {
    deletedOrphanCount = await deleteOrphanObjects(context, orphanObjects);
  }

  const summary = buildSummary(
      context,
      managerDocuments,
      references,
      policyChecks,
      objectChecks,
      orphanObjects,
      deletedOrphanCount,
      deletionDecision,
  );
  if (options.countsOnly) {
    const totals = countsOnly(summary);
    console.log(JSON.stringify(totals, null, 2));
    if (options.strict && !totals.ready) process.exitCode = 1;
    return;
  }

  const reportPath = writeReport(summary, options.outputPath);
  summary.reportPath = reportPath;

  if (options.json) {
    console.log(JSON.stringify(summary, null, 2));
  } else {
    printSummary(summary, options.deleteOrphans);
  }

  if (options.strict && hasBlockingIssue(summary)) {
    process.exitCode = 1;
  }
}

function parseOptions(args) {
  const countsOnly = args.includes("--counts-only");
  if (countsOnly && args.some((arg) => !["--counts-only", "--strict", "--json", "--help", "-h"].includes(arg))) {
    throw new Error("집계 전용 조회에는 파일 출력과 정리 옵션을 사용할 수 없습니다.");
  }
  const options = {
    countsOnly,
    help: false,
    json: false,
    strict: false,
    deleteOrphans: false,
    apply: false,
    force: false,
    maxDelete: 20,
    outputPath: "",
  };

  for (let index = 0; index < args.length; index++) {
    const argument = args[index];
    if (argument === "--help" || argument === "-h") {
      options.help = true;
    } else if (argument === "--json") {
      options.json = true;
    } else if (argument === "--strict") {
      options.strict = true;
    } else if (argument === "--delete-orphans") {
      options.deleteOrphans = true;
    } else if (argument === "--apply") {
      options.apply = true;
    } else if (argument === "--force") {
      options.force = true;
    } else if (argument === "--max-delete" && args[index + 1]) {
      options.maxDelete = Math.max(Number(args[index + 1]) || 0, 0);
      index += 1;
    } else if (argument === "--output" && args[index + 1]) {
      options.outputPath = args[index + 1];
      index += 1;
    }
  }

  return options;
}

function printHelp() {
  console.log("매니저 서류 Storage / Firestore 메타데이터 점검");
  console.log("");
  console.log("사용법");
  console.log("  node check-manager-document-storage.js");
  console.log("  node check-manager-document-storage.js --json");
  console.log("  node check-manager-document-storage.js --counts-only --strict");
  console.log("- --counts-only는 상세 파일 없이 집계만 출력합니다. --strict와 함께 쓰면 구형·미참조 자료도 확인합니다.");
  console.log("  node check-manager-document-storage.js --strict");
  console.log("  node check-manager-document-storage.js --delete-orphans");
  console.log("  node check-manager-document-storage.js --delete-orphans --apply");
  console.log("");
  console.log("- users 컬렉션의 MANAGER 문서에서 managerDocumentFiles / managerDocumentFilePaths / 레거시 경로를 읽습니다.");
  console.log("- manager-documents/ 아래 실제 Storage 객체와 비교해 누락, 경로 불일치, 고아 파일 후보를 찾습니다.");
  console.log("- license / nursingLicense canonical 1종 계약과 레거시 이관 후보, 이미지 MIME / 10 MiB 경계를 함께 점검합니다.");
  console.log("- --delete-orphans 는 삭제 후보만 계산하고, 실제 삭제는 --apply 를 함께 줘야 합니다.");
  console.log("- 누락 객체나 경로 불일치가 있으면 기본적으로 삭제를 막고, 정말 필요할 때만 --force 로 우회합니다.");
  console.log("- 대량 삭제 방지를 위해 기본 최대 삭제 수는 20개이며, --max-delete 로 조정할 수 있습니다.");
}

async function loadManagerDocuments(context) {
  const userDocuments = await listCollectionDocuments(context, "users");
  const managers = [];
  for (const document of userDocuments) {
    const data = fromFirestoreDocument(document);
    if (data.role !== "MANAGER") {
      continue;
    }
    managers.push({
      id: document.name.split("/").pop(),
      name: sanitizeText(data.name) || "이름 없음",
      email: sanitizeText(data.email),
      documentSummary: sanitizeText(data.managerDocumentSummary),
      documentStatus: sanitizeText(data.managerDocumentStatus),
      originalsDeletedAt: data.managerDocumentOriginalsDeletedAt || null,
      documentFiles: isPlainObject(data.managerDocumentFiles) ? data.managerDocumentFiles : {},
      documentFilePaths: isPlainObject(data.managerDocumentFilePaths) ? data.managerDocumentFilePaths : {},
      legacyPaths: {
        idCard: data.managerIdCardStoragePath,
        license: data.managerLicenseStoragePath,
        healthCertificate: data.managerHealthCertificateStoragePath,
        criminalRecord: data.managerCriminalRecordStoragePath,
      },
    });
  }
  managers.sort((left, right) => left.email.localeCompare(right.email, "ko-KR"));
  return managers;
}

function collectReferences(managerDocuments) {
  const references = [];
  for (const manager of managerDocuments) {
    for (const documentKey of DOCUMENT_KEYS) {
      const metadata = isPlainObject(manager.documentFiles[documentKey])
          ? manager.documentFiles[documentKey]
          : null;
      const rawMetadataPath = metadata?.fullPath;
      const rawPathMapPath = manager.documentFilePaths[documentKey];
      const rawLegacyPath = manager.legacyPaths[documentKey];
      const metadataPath = sanitizeText(rawMetadataPath);
      const metadataFileName = sanitizeText(metadata?.fileName);
      const pathMapPath = sanitizeText(rawPathMapPath);
      const legacyPath = sanitizeText(rawLegacyPath);
      const requiresAlias = REQUIRED_ALIAS_KEYS.has(documentKey);
      const hasAlias = rawLegacyPath !== undefined && rawLegacyPath !== null;
      const distinctPaths = Array.from(new Set(
          [metadataPath, pathMapPath, legacyPath].filter(Boolean),
      ));
      if (!distinctPaths.length) {
        continue;
      }

      references.push({
        managerId: manager.id,
        managerName: manager.name,
        managerEmail: manager.email,
        documentKey,
        policyKind: CANONICAL_DOCUMENT_KEYS.includes(documentKey)
            ? "canonical"
            : "legacy",
        metadataPath,
        pathMapPath,
        legacyPath,
        fullPath: metadataPath || pathMapPath || legacyPath,
        fileName: metadataFileName,
        uploadedAt: metadata?.uploadedAt || "",
        contentType: sanitizeText(metadata?.contentType),
        pathMismatch: !metadataPath ||
          !pathMapPath ||
          (requiresAlias && !legacyPath) ||
          !isExactNonEmptyString(rawMetadataPath) ||
          !isExactNonEmptyString(rawPathMapPath) ||
          (
            requiresAlias &&
            !isExactNonEmptyString(rawLegacyPath)
          ) ||
          (
            !requiresAlias &&
            hasAlias &&
            (!isExactNonEmptyString(rawLegacyPath) || legacyPath !== metadataPath)
          ) ||
          distinctPaths.length > 1 ||
          !isExpectedManagerDocumentPath(metadataPath, manager.id, documentKey),
      });
    }
  }
  return references;
}

function analyzeManagerDocumentPolicy(managerDocuments) {
  return managerDocuments.map((manager) => {
    const canonicalKeys = CANONICAL_DOCUMENT_KEYS.filter((documentKey) =>
      hasDocumentReference(manager, documentKey),
    );
    const legacyKeys = LEGACY_DOCUMENT_KEYS.filter((documentKey) =>
      hasDocumentReference(manager, documentKey),
    );
    const requiresCanonical = manager.documentStatus === "PENDING_REVIEW" ||
      (
        ["APPROVED", "REJECTED"].includes(manager.documentStatus) &&
        !manager.originalsDeletedAt
      );
    const issues = [];
    if (canonicalKeys.length > 1) {
      issues.push("canonical 자격 증빙이 둘 이상입니다.");
    } else if (requiresCanonical && canonicalKeys.length !== 1) {
      issues.push("심사 상태에 필요한 canonical 자격 증빙 1종이 없습니다.");
    }
    return {
      managerId: manager.id,
      managerEmail: manager.email,
      documentStatus: manager.documentStatus,
      canonicalKeys,
      legacyKeys,
      migrationRequired: legacyKeys.length > 0,
      issues,
    };
  });
}

function hasDocumentReference(manager, documentKey) {
  const metadata = manager.documentFiles?.[documentKey];
  return Boolean(
      sanitizeText(metadata?.fullPath) ||
      sanitizeText(manager.documentFilePaths?.[documentKey]) ||
      sanitizeText(manager.legacyPaths?.[documentKey]),
  );
}

async function resolveStorageChecks(context, references) {
  return Promise.all(references.map(async (reference) => {
    const storageObject = await getStorageObject(context, reference.fullPath);
    return {
      ...reference,
      objectExists: Boolean(storageObject),
      storagePolicyMismatch: storageObject
          ? hasStoragePolicyMismatch(reference, storageObject)
          : false,
      storageObject: storageObject ? {
        name: sanitizeText(storageObject.name),
        contentType: sanitizeText(storageObject.contentType),
        size: Number(storageObject.size || 0),
        updated: sanitizeText(storageObject.updated),
      } : null,
    };
  }));
}

function hasStoragePolicyMismatch(reference, storageObject) {
  const contentType = sanitizeText(storageObject?.contentType);
  const size = Number(storageObject?.size);
  return !ALLOWED_CONTENT_TYPES.has(contentType) ||
    !Number.isSafeInteger(size) ||
    size <= 0 ||
    size > MAX_DOCUMENT_SIZE ||
    (Boolean(reference.contentType) && reference.contentType !== contentType);
}

function resolveOrphanObjects(storageObjects, references) {
  const referencedPaths = new Set(references.map((reference) => reference.fullPath));
  return storageObjects
      .filter((storageObject) => !referencedPaths.has(sanitizeText(storageObject.name)))
      .map((storageObject) => ({
        name: sanitizeText(storageObject.name),
        contentType: sanitizeText(storageObject.contentType),
        size: Number(storageObject.size || 0),
        updated: sanitizeText(storageObject.updated),
      }))
      .sort((left, right) => left.name.localeCompare(right.name, "ko-KR"));
}

async function deleteOrphanObjects(context, orphanObjects) {
  let deletedCount = 0;
  for (const orphanObject of orphanObjects) {
    const deleted = await deleteStorageObject(context, orphanObject.name);
    if (deleted) {
      deletedCount += 1;
    }
  }
  return deletedCount;
}

function resolveDeletionDecision(input, options) {
  const missingObjectCount = input.objectChecks.filter((item) => !item.objectExists).length;
  const pathMismatchCount = input.objectChecks.filter((item) => item.pathMismatch).length;
  const storagePolicyMismatchCount = input.objectChecks
      .filter((item) => item.storagePolicyMismatch).length;
  const policyViolationCount = input.policyChecks
      .filter((item) => item.issues.length > 0).length;
  const candidateCount = input.orphanObjects.length;
  const blockedReasons = [];

  if (!options.deleteOrphans) {
    return {
      requested: false,
      applyRequested: false,
      shouldDelete: false,
      blocked: false,
      blockedReasons,
      candidateCount,
      maxDelete: options.maxDelete,
    };
  }

  if (!candidateCount) {
    blockedReasons.push("삭제할 고아 파일이 없습니다.");
  }
  if (!options.apply) {
    blockedReasons.push("--apply 없이 실행되어 삭제를 수행하지 않았습니다.");
  }
  if (!options.force && missingObjectCount > 0) {
    blockedReasons.push("누락 객체가 있어 메타데이터와 Storage 상태를 먼저 정리해야 합니다.");
  }
  if (!options.force && pathMismatchCount > 0) {
    blockedReasons.push("경로 불일치가 있어 잘못된 파일 삭제를 막기 위해 중단했습니다.");
  }
  if (!options.force && storagePolicyMismatchCount > 0) {
    blockedReasons.push("MIME 또는 크기 정책 위반 객체가 있어 삭제를 중단했습니다.");
  }
  if (!options.force && policyViolationCount > 0) {
    blockedReasons.push("canonical 자격 증빙 정책 위반이 있어 삭제를 중단했습니다.");
  }
  if (options.maxDelete > 0 && candidateCount > options.maxDelete) {
    blockedReasons.push(`삭제 후보가 ${candidateCount}건이라 최대 삭제 수 ${options.maxDelete}건을 넘습니다.`);
  }

  return {
    requested: true,
    applyRequested: options.apply,
    shouldDelete: blockedReasons.length === 0,
    blocked: blockedReasons.length > 0,
    blockedReasons,
    candidateCount,
    maxDelete: options.maxDelete,
    force: options.force,
  };
}

function buildSummary(
    context,
    managerDocuments,
    references,
    policyChecks,
    objectChecks,
    orphanObjects,
    deletedOrphanCount,
    deletionDecision,
) {
  const missingObjects = objectChecks.filter((item) => !item.objectExists);
  const pathMismatches = objectChecks.filter((item) => item.pathMismatch);
  const storagePolicyMismatches = objectChecks
      .filter((item) => item.storagePolicyMismatch);
  const managersWithReferences = new Set(objectChecks.map((item) => item.managerId));
  const legacyOnlyReferences = objectChecks.filter((item) =>
    !item.metadataPath && !item.pathMapPath && Boolean(item.legacyPath),
  );
  const policyViolations = policyChecks.filter((item) => item.issues.length > 0);
  const migrationCandidates = policyChecks.filter((item) => item.migrationRequired);

  return {
    projectId: context.projectId,
    storageBucket: context.storageBucket,
    checkedAt: new Date().toISOString(),
    managerCount: managerDocuments.length,
    managerWithDocumentReferenceCount: managersWithReferences.size,
    referencedFileCount: objectChecks.length,
    matchedFileCount: objectChecks.length - missingObjects.length,
    missingObjectCount: missingObjects.length,
    pathMismatchCount: pathMismatches.length,
    storagePolicyMismatchCount: storagePolicyMismatches.length,
    legacyOnlyReferenceCount: legacyOnlyReferences.length,
    policyViolationCount: policyViolations.length,
    legacyMigrationCandidateCount: migrationCandidates.length,
    orphanObjectCount: orphanObjects.length,
    deletedOrphanCount,
    orphanDeletion: {
      requested: Boolean(deletionDecision?.requested),
      applyRequested: Boolean(deletionDecision?.applyRequested),
      applied: Boolean(deletionDecision?.shouldDelete),
      blocked: Boolean(deletionDecision?.blocked),
      blockedReasons: deletionDecision?.blockedReasons || [],
      candidateCount: deletionDecision?.candidateCount || 0,
      maxDelete: deletionDecision?.maxDelete || 0,
      force: Boolean(deletionDecision?.force),
    },
    missingObjects,
    pathMismatches,
    storagePolicyMismatches,
    legacyOnlyReferences,
    policyViolations,
    migrationCandidates,
    orphanObjects,
  };
}

// 새 필드가 추가되어도 식별 정보는 집계나 파일로 흘러가지 않게 허용한 건수만 남긴다.
function countsOnly(summary) {
  const counts = {};
  for (const key of [
    "managerCount", "managerWithDocumentReferenceCount", "referencedFileCount", "matchedFileCount",
    "missingObjectCount", "pathMismatchCount", "storagePolicyMismatchCount", "legacyOnlyReferenceCount",
    "policyViolationCount", "legacyMigrationCandidateCount", "orphanObjectCount", "deletedOrphanCount",
  ]) {
    if (!Number.isSafeInteger(summary[key]) || summary[key] < 0) throw new Error("유효하지 않은 집계입니다.");
    counts[key] = summary[key];
  }
  const mismatches = summary.storagePolicyMismatches;
  counts.unsupportedFormatCount = mismatches.filter((row) =>
    !ALLOWED_CONTENT_TYPES.has(row.storageObject?.contentType)).length;
  counts.invalidFileSizeCount = mismatches.filter((row) =>
    !Number.isSafeInteger(row.storageObject?.size) || row.storageObject.size <= 0 ||
    row.storageObject.size > MAX_DOCUMENT_SIZE).length;
  counts.approvedMissingQualificationCount = summary.policyViolations.filter((row) =>
    row.documentStatus === "APPROVED" && row.canonicalKeys.length === 0).length;
  counts.ready = !hasBlockingIssue(summary) && counts.legacyMigrationCandidateCount === 0 &&
    counts.orphanObjectCount === 0 && counts.legacyOnlyReferenceCount === 0;
  return counts;
}

function writeReport(summary, outputPath) {
  const reportPath = outputPath
      ? path.resolve(process.cwd(), outputPath)
      : path.resolve(
          process.cwd(),
          "reports",
          `manager-document-storage-check-${buildTimestampToken()}.json`,
      );
  fs.mkdirSync(path.dirname(reportPath), {recursive: true});
  fs.writeFileSync(reportPath, `${JSON.stringify(summary, null, 2)}\n`, "utf8");
  return reportPath;
}

function printSummary(summary, deleteOrphans) {
  console.log("매니저 서류 Storage 점검");
  console.log(`- 프로젝트: ${summary.projectId}`);
  console.log(`- 버킷: ${summary.storageBucket}`);
  console.log(`- 매니저 계정 수: ${summary.managerCount}`);
  console.log(`- 서류 참조가 있는 매니저 수: ${summary.managerWithDocumentReferenceCount}`);
  console.log(`- 참조 파일 수: ${summary.referencedFileCount}`);
  console.log(`- 실제 Storage 객체 일치 수: ${summary.matchedFileCount}`);
  console.log(`- 누락 객체 수: ${summary.missingObjectCount}`);
  console.log(`- 경로 불일치 수: ${summary.pathMismatchCount}`);
  console.log(`- MIME/크기 정책 위반 수: ${summary.storagePolicyMismatchCount}`);
  console.log(`- 레거시 경로만 있는 참조 수: ${summary.legacyOnlyReferenceCount}`);
  console.log(`- canonical 정책 위반 매니저 수: ${summary.policyViolationCount}`);
  console.log(`- 레거시 이관 후보 매니저 수: ${summary.legacyMigrationCandidateCount}`);
  console.log(`- 고아 파일 수: ${summary.orphanObjectCount}`);
  if (deleteOrphans) {
    console.log(`- 삭제한 고아 파일 수: ${summary.deletedOrphanCount}`);
    if (summary.orphanDeletion.blockedReasons.length) {
      console.log("- 삭제 차단 사유:");
      for (const reason of summary.orphanDeletion.blockedReasons) {
        console.log(`  - ${reason}`);
      }
    }
  }
  console.log(`- 리포트: ${summary.reportPath}`);

  if (summary.missingObjects.length) {
    console.log("");
    console.log("누락 객체:");
    for (const item of summary.missingObjects) {
      console.log(`- ${item.managerEmail} | ${item.documentKey} | ${item.fullPath}`);
    }
  }

  if (summary.pathMismatches.length) {
    console.log("");
    console.log("경로 불일치:");
    for (const item of summary.pathMismatches) {
      console.log(
          `- ${item.managerEmail} | ${item.documentKey} | metadata=${item.metadataPath || "-"} | map=${item.pathMapPath || "-"} | legacy=${item.legacyPath || "-"}`,
      );
    }
  }

  if (summary.storagePolicyMismatches.length) {
    console.log("");
    console.log("MIME/크기 정책 위반:");
    for (const item of summary.storagePolicyMismatches) {
      console.log(`- ${item.managerEmail} | ${item.documentKey} | ${item.fullPath}`);
    }
  }

  if (summary.orphanObjectCount) {
    console.log("");
    console.log("고아 파일 후보:");
    for (const item of summary.orphanObjects) {
      console.log(`- ${item.name}`);
    }
  }

  if (summary.policyViolations.length) {
    console.log("");
    console.log("canonical 정책 위반:");
    for (const item of summary.policyViolations) {
      console.log(`- ${item.managerEmail} | ${item.issues.join(" ")}`);
    }
  }
}

function hasBlockingIssue(summary) {
  return summary.missingObjectCount > 0 ||
    summary.pathMismatchCount > 0 ||
    summary.storagePolicyMismatchCount > 0 ||
    summary.policyViolationCount > 0;
}

function fromFirestoreDocument(document) {
  return fromFirestoreMap(document?.fields || {});
}

function fromFirestoreMap(fields) {
  const result = {};
  for (const [key, value] of Object.entries(fields || {})) {
    result[key] = fromFirestoreValue(value);
  }
  return result;
}

function fromFirestoreValue(value) {
  if (!value || typeof value !== "object") {
    return null;
  }
  if ("stringValue" in value) {
    return value.stringValue;
  }
  if ("integerValue" in value) {
    return Number(value.integerValue);
  }
  if ("doubleValue" in value) {
    return Number(value.doubleValue);
  }
  if ("booleanValue" in value) {
    return Boolean(value.booleanValue);
  }
  if ("timestampValue" in value) {
    return value.timestampValue;
  }
  if ("nullValue" in value) {
    return null;
  }
  if ("mapValue" in value) {
    return fromFirestoreMap(value.mapValue?.fields || {});
  }
  if ("arrayValue" in value) {
    return (value.arrayValue?.values || []).map((entry) => fromFirestoreValue(entry));
  }
  return null;
}

function isPlainObject(value) {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function sanitizeText(value) {
  if (value === null || value === undefined) {
    return "";
  }
  return String(value).trim();
}

function isExpectedManagerDocumentPath(value, managerId, documentKey) {
  if (!isExactNonEmptyString(value) ||
      !isExactNonEmptyString(managerId) ||
      !isExactNonEmptyString(documentKey)) {
    return false;
  }
  const segments = value.split("/");
  return segments.length === 4 &&
    segments[0] === "manager-documents" &&
    segments[1] === managerId &&
    segments[2] === documentKey &&
    DOCUMENT_KEYS.includes(segments[2]) &&
    Boolean(segments[3]);
}

function isExactNonEmptyString(value) {
  return typeof value === "string" && value.length > 0 && value.trim() === value;
}

function buildTimestampToken() {
  const now = new Date();
  return [
    String(now.getFullYear()),
    String(now.getMonth() + 1).padStart(2, "0"),
    String(now.getDate()).padStart(2, "0"),
    "-",
    String(now.getHours()).padStart(2, "0"),
    String(now.getMinutes()).padStart(2, "0"),
    String(now.getSeconds()).padStart(2, "0"),
  ].join("");
}

if (require.main === module) {
  main().catch((error) => {
    console.error("매니저 서류 Storage 점검 중 오류가 발생했습니다.");
    if (!process.argv.includes("--counts-only")) console.error(error);
    process.exitCode = 1;
  });
}

module.exports = {
  countsOnly,
  parseOptions,
  analyzeManagerDocumentPolicy,
  collectReferences,
  hasStoragePolicyMismatch,
  isExpectedManagerDocumentPath,
};

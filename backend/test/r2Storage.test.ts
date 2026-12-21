import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { GetObjectCommand, PutObjectCommand } from "@aws-sdk/client-s3";
import { getPublicCapabilities, loadConfig } from "../src/config/env.js";
import { sanitizeForLog } from "../src/lib/logger.js";
import { createR2ClientFromConfig, R2ObjectStorageClient } from "../src/storage/r2Client.js";
import {
  buildOwnerObjectKey,
  sanitizeFilename,
  StorageError,
} from "../src/storage/types.js";

describe("R2 storage foundation", () => {
  it("handles missing R2 configuration gracefully without breaking startup or capabilities", async () => {
    const config = loadConfig({});
    const capabilities = getPublicCapabilities(config);
    assert.equal(capabilities.storage.r2, false);

    const client = createR2ClientFromConfig(config);
    assert.equal(client.isConfigured(), false);

    await assert.rejects(
      () =>
        client.createPresignedUpload({
          ownerId: "owner-1",
          filename: "notes.txt",
          mimeType: "text/plain",
          sizeBytes: 128,
        }),
      (err: unknown) => err instanceof StorageError && err.code === "STORAGE_NOT_CONFIGURED",
    );

    await assert.rejects(
      () =>
        client.createPresignedDownload({
          objectKey: "owners/abc/files/11111111-1111-4111-8111-111111111111",
          filename: "notes.txt",
          mimeType: "text/plain",
        }),
      (err: unknown) => err instanceof StorageError && err.code === "STORAGE_NOT_CONFIGURED",
    );
  });

  it("validates MIME allowlist and rejects disallowed or malformed MIME types", async () => {
    const client = new R2ObjectStorageClient({
      accountId: "acct123",
      accessKeyId: "ak123",
      secretAccessKey: "sk123",
      bucketName: "ari-private-test",
      presigner: async () => "https://acct123.r2.cloudflarestorage.com/ari-private-test/signed",
    });

    for (const badMime of [
      "text/html",
      "image/svg+xml",
      "application/x-msdownload",
      "image/png; charset=utf-8",
      "not-a-mime",
    ]) {
      await assert.rejects(
        () =>
          client.createPresignedUpload({
            ownerId: "owner-1",
            filename: "payload.bin",
            mimeType: badMime,
            sizeBytes: 256,
          }),
        (err: unknown) => err instanceof StorageError && err.code === "INVALID_MIME_TYPE",
      );
    }

    const valid = await client.createPresignedUpload({
      ownerId: "owner-1",
      filename: "photo.png",
      mimeType: "  IMAGE/PNG ",
      sizeBytes: 512,
    });
    assert.equal(valid.mimeType, "image/png");
    assert.equal(valid.requiredHeaders["Content-Type"], "image/png");
  });

  it("enforces maximum and positive integer file size limits", async () => {
    const client = new R2ObjectStorageClient({
      accountId: "acct123",
      accessKeyId: "ak123",
      secretAccessKey: "sk123",
      bucketName: "ari-private-test",
      maxFileSizeBytes: 1_024,
      presigner: async () => "https://acct123.r2.cloudflarestorage.com/ari-private-test/signed",
    });

    await assert.rejects(
      () =>
        client.createPresignedUpload({
          ownerId: "owner-1",
          filename: "huge.pdf",
          mimeType: "application/pdf",
          sizeBytes: 1_025,
        }),
      (err: unknown) => err instanceof StorageError && err.code === "FILE_TOO_LARGE",
    );

    for (const badSize of [0, -10, 12.5, Number.NaN]) {
      await assert.rejects(
        () =>
          client.createPresignedUpload({
            ownerId: "owner-1",
            filename: "bad.pdf",
            mimeType: "application/pdf",
            sizeBytes: badSize,
          }),
        (err: unknown) => err instanceof StorageError && err.code === "INVALID_FILE_SIZE",
      );
    }
  });

  it("sanitizes filenames against traversal, separators, quotes, and excessive length", () => {
    assert.equal(sanitizeFilename("../../etc/passwd"), "passwd");
    assert.equal(sanitizeFilename("C:\\Users\\tushar\\my \"draft\";report.pdf"), "my _draft__report.pdf");
    assert.equal(sanitizeFilename(".../\u0000/.hidden..txt"), "hidden.txt");
    assert.equal(sanitizeFilename("..."), "attachment");

    const longName = `${"a".repeat(220)}.pdf`;
    const shortened = sanitizeFilename(longName);
    assert.ok(shortened.length <= 180);
    assert.ok(shortened.endsWith(".pdf"));

    assert.throws(
      () => sanitizeFilename("   "),
      (err: unknown) => err instanceof StorageError && err.code === "INVALID_FILENAME",
    );
  });

  it("generates isolated server-controlled UUID object keys per owner", () => {
    const keyA1 = buildOwnerObjectKey("owner-alpha", "11111111-1111-4111-8111-111111111111");
    const keyA2 = buildOwnerObjectKey("../owner-alpha", "22222222-2222-4222-8222-222222222222");
    const keyB1 = buildOwnerObjectKey("owner-beta", "11111111-1111-4111-8111-111111111111");

    assert.match(keyA1, /^owners\/[a-f0-9]{32}\/files\/11111111-1111-4111-8111-111111111111$/);
    assert.equal(keyA2.includes(".."), false);
    assert.notEqual(keyA1.split("/")[1], keyB1.split("/")[1]);
    assert.equal(keyA1, buildOwnerObjectKey("owner-alpha", "11111111-1111-4111-8111-111111111111"));

    assert.throws(
      () => buildOwnerObjectKey("   "),
      (err: unknown) => err instanceof StorageError && err.code === "INVALID_OWNER",
    );
  });

  it("enforces short-lived presigned URL expiration bounds and private bucket command options", async () => {
    const capturedCommands: Array<{ command: unknown; expiresIn: number }> = [];
    const fixedNow = 1_700_000_000_000;
    const client = new R2ObjectStorageClient({
      accountId: "acct123",
      accessKeyId: "ak123",
      secretAccessKey: "sk123",
      bucketName: "ari-private-test",
      uploadPresignTtlSeconds: 300,
      downloadPresignTtlSeconds: 120,
      now: () => fixedNow,
      presigner: async (_s3, command, options) => {
        capturedCommands.push({ command, expiresIn: options.expiresIn });
        return "https://acct123.r2.cloudflarestorage.com/ari-private-test/key?X-Amz-Signature=deadbeef";
      },
    });

    const upload = await client.createPresignedUpload({
      ownerId: "owner-1",
      filename: "../report\"v1\".pdf",
      mimeType: "application/pdf",
      sizeBytes: 4_096,
      objectUuid: "33333333-3333-4333-8333-333333333333",
    });
    assert.equal(upload.expiresInSeconds, 300);
    assert.equal(upload.expiresAt, new Date(fixedNow + 300_000).toISOString());
    assert.equal(upload.sanitizedFilename, "report_v1_.pdf");
    assert.equal(upload.requiredHeaders["Content-Length"], "4096");

    const putCmd = capturedCommands[0]?.command;
    assert.ok(putCmd instanceof PutObjectCommand);
    assert.equal(putCmd.input.ACL, undefined);
    assert.equal(putCmd.input.ContentLength, 4_096);

    const download = await client.createPresignedDownload({
      objectKey: upload.objectKey,
      filename: "report\"v1\".pdf",
      mimeType: "application/pdf",
    });
    assert.equal(download.expiresInSeconds, 120);
    assert.equal(download.expiresAt, new Date(fixedNow + 120_000).toISOString());

    const getCmd = capturedCommands[1]?.command;
    assert.ok(getCmd instanceof GetObjectCommand);
    assert.equal(getCmd.input.ResponseContentDisposition, 'attachment; filename="report_v1_.pdf"');

    await assert.rejects(
      () =>
        client.createPresignedUpload({
          ownerId: "owner-1",
          filename: "a.pdf",
          mimeType: "application/pdf",
          sizeBytes: 100,
          ttlSeconds: 901,
        }),
      (err: unknown) => err instanceof StorageError && err.code === "INVALID_TTL",
    );

    await assert.rejects(
      () =>
        client.createPresignedDownload({
          objectKey: upload.objectKey,
          filename: "a.pdf",
          mimeType: "application/pdf",
          ttlSeconds: 10,
        }),
      (err: unknown) => err instanceof StorageError && err.code === "INVALID_TTL",
    );

    assert.throws(
      () => loadConfig({ R2_UPLOAD_PRESIGN_TTL_SECONDS: "3600" }),
      /Too big|3600|900/,
    );
  });

  it("redacts presigned URLs, R2 keys, and AWS signature query parameters from logs", () => {
    const samplePresigned =
      "https://acct123.r2.cloudflarestorage.com/bucket/key?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Credential=ak123%2F20261221%2Fauto%2Fs3%2Faws4_request&X-Amz-Signature=supersecret999&X-Amz-Security-Token=tok123";

    const sanitized = sanitizeForLog({
      r2_access_key_id: "ak123",
      r2_secret_access_key: "sk123",
      uploadUrl: samplePresigned,
      downloadUrl: samplePresigned,
      errorDetail: `PUT failed for ${samplePresigned}`,
      bucketName: "ari-private",
    }) as Record<string, unknown>;

    assert.equal(sanitized.r2_access_key_id, "[REDACTED]");
    assert.equal(sanitized.r2_secret_access_key, "[REDACTED]");
    assert.equal(sanitized.uploadUrl, "[REDACTED]");
    assert.equal(sanitized.downloadUrl, "[REDACTED]");
    assert.equal(sanitized.bucketName, "ari-private");

    const errorDetail = String(sanitized.errorDetail);
    assert.equal(errorDetail.includes("supersecret999"), false);
    assert.equal(errorDetail.includes("ak123"), false);
    assert.equal(errorDetail.includes("tok123"), false);
    assert.match(errorDetail, /X-Amz-Signature=\[REDACTED\]/);
    assert.match(errorDetail, /X-Amz-Credential=\[REDACTED\]/);
    assert.match(errorDetail, /X-Amz-Security-Token=\[REDACTED\]/);
  });

  it("uses real AWS SDK v3 presigner to enforce Content-Type, Content-Length, and optional SHA-256 without CRC32 injection", async () => {
    const client = new R2ObjectStorageClient({
      accountId: "00000000000000000000000000000000",
      accessKeyId: "test-access-key",
      secretAccessKey: "test-secret-key",
      bucketName: "ari-private-bucket",
      uploadPresignTtlSeconds: 300,
      downloadPresignTtlSeconds: 120,
    });

    // 1. Presigned PUT without SHA-256: no empty-body CRC32 injection, signs content-length & content-type.
    const putNoSha = await client.createPresignedUpload({
      ownerId: "owner-1",
      filename: "notes.txt",
      mimeType: "text/plain",
      sizeBytes: 256,
      objectUuid: "44444444-4444-4444-8444-444444444444",
    });
    const noShaUrl = new URL(putNoSha.uploadUrl);
    assert.equal(noShaUrl.protocol, "https:");
    assert.equal(
      noShaUrl.host,
      "ari-private-bucket.00000000000000000000000000000000.r2.cloudflarestorage.com",
    );
    assert.equal(noShaUrl.searchParams.get("X-Amz-Algorithm"), "AWS4-HMAC-SHA256");
    assert.equal(noShaUrl.searchParams.get("X-Amz-Expires"), "300");
    assert.ok(noShaUrl.searchParams.get("X-Amz-Signature"));
    assert.equal(noShaUrl.searchParams.get("x-amz-checksum-crc32"), null);
    assert.equal(noShaUrl.searchParams.get("x-amz-sdk-checksum-algorithm"), null);

    const noShaSignedHeaders = (noShaUrl.searchParams.get("X-Amz-SignedHeaders") ?? "").split(";");
    assert.ok(noShaSignedHeaders.includes("content-type"));
    assert.ok(noShaSignedHeaders.includes("content-length"));
    assert.ok(noShaSignedHeaders.includes("host"));
    assert.equal(noShaSignedHeaders.includes("x-amz-checksum-sha256"), false);
    assert.deepEqual(putNoSha.requiredHeaders, {
      "Content-Type": "text/plain",
      "Content-Length": "256",
    });

    // 2. Presigned PUT with SHA-256: signs x-amz-checksum-sha256 as a required header (not hoisted away).
    const sha256 = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";
    const putWithSha = await client.createPresignedUpload({
      ownerId: "owner-1",
      filename: "spec.pdf",
      mimeType: "application/pdf",
      sizeBytes: 4_096,
      sha256Base64: sha256,
      objectUuid: "55555555-5555-4555-8555-555555555555",
    });
    const shaUrl = new URL(putWithSha.uploadUrl);
    assert.equal(shaUrl.searchParams.get("x-amz-checksum-crc32"), null);
    assert.equal(shaUrl.searchParams.get("x-amz-sdk-checksum-algorithm"), null);
    assert.equal(shaUrl.searchParams.get("x-amz-checksum-sha256"), null);

    const shaSignedHeaders = (shaUrl.searchParams.get("X-Amz-SignedHeaders") ?? "").split(";");
    assert.ok(shaSignedHeaders.includes("content-type"));
    assert.ok(shaSignedHeaders.includes("content-length"));
    assert.ok(shaSignedHeaders.includes("x-amz-checksum-sha256"));
    assert.ok(shaSignedHeaders.includes("host"));
    assert.deepEqual(putWithSha.requiredHeaders, {
      "Content-Type": "application/pdf",
      "Content-Length": "4096",
      "x-amz-checksum-sha256": sha256,
    });

    // 3. Presigned GET remains short-lived and enforces attachment disposition.
    const getRes = await client.createPresignedDownload({
      objectKey: putWithSha.objectKey,
      filename: "spec.pdf",
      mimeType: "application/pdf",
    });
    const getUrl = new URL(getRes.downloadUrl);
    assert.equal(getUrl.protocol, "https:");
    assert.equal(getUrl.searchParams.get("X-Amz-Expires"), "120");
    assert.equal(
      getUrl.searchParams.get("response-content-disposition"),
      'attachment; filename="spec.pdf"',
    );
    assert.equal(getUrl.searchParams.get("response-content-type"), "application/pdf");

    // 4. Rejects non-HTTPS endpoints and invalid SHA-256 digests.
    assert.throws(
      () =>
        new R2ObjectStorageClient({
          accountId: "acct123",
          accessKeyId: "ak123",
          secretAccessKey: "sk123",
          bucketName: "ari-private-bucket",
          endpoint: "http://insecure.r2.example.com",
        }),
      (err: unknown) => err instanceof StorageError && err.code === "STORAGE_NOT_CONFIGURED",
    );

    await assert.rejects(
      () =>
        client.createPresignedUpload({
          ownerId: "owner-1",
          filename: "spec.pdf",
          mimeType: "application/pdf",
          sizeBytes: 128,
          sha256Base64: "not-valid-base64",
        }),
      (err: unknown) => err instanceof StorageError && err.code === "INVALID_CHECKSUM",
    );

    // 5. Cryptographic signature pins Content-Type, Content-Length, and checksum (tampering invalidates SigV4).
    const payloadA = await client.createPresignedUpload({
      ownerId: "owner-1",
      filename: "diagram.png",
      mimeType: "image/png",
      sizeBytes: 512,
      sha256Base64: sha256,
      objectUuid: "66666666-6666-4666-8666-666666666666",
    });
    const payloadB = await client.createPresignedUpload({
      ownerId: "owner-1",
      filename: "diagram.png",
      mimeType: "text/plain",
      sizeBytes: 512,
      sha256Base64: sha256,
      objectUuid: "66666666-6666-4666-8666-666666666666",
    });
    const sigA = new URL(payloadA.uploadUrl).searchParams.get("X-Amz-Signature");
    const sigB = new URL(payloadB.uploadUrl).searchParams.get("X-Amz-Signature");
    assert.ok(sigA && sigB);
    assert.notEqual(sigA, sigB);

    const badSha = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=";
    const payloadC = await client.createPresignedUpload({
      ownerId: "owner-1",
      filename: "diagram.png",
      mimeType: "image/png",
      sizeBytes: 512,
      sha256Base64: badSha,
      objectUuid: "66666666-6666-4666-8666-666666666666",
    });
    const sigC = new URL(payloadC.uploadUrl).searchParams.get("X-Amz-Signature");
    assert.notEqual(sigA, sigC);

    // 6. Server-controlled object keys differ cleanly even for colliding filenames across owners.
    assert.notEqual(
      buildOwnerObjectKey("owner-1", "77777777-7777-4777-8777-777777777777"),
      buildOwnerObjectKey("owner-2", "77777777-7777-4777-8777-777777777777"),
    );
  });
});

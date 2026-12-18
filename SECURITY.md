# Security

Report vulnerabilities privately through [GitHub vulnerability reporting](https://github.com/QRun-IO/qbit-printing/security/advisories/new), or `contact@kingsrook.com` if that channel is unavailable. Include affected versions, a minimal synthetic reproduction and expected versus actual authorization behavior. Ordinary source changes and pull requests belong in Gitea. Do not put enrollment codes, bearer credentials, customer documents or exploit details in public issues.

The supported release line is 1.0.x for QQQ 4.1+. The 1.2.0-RC.8 candidate targets QQQ 4.3.0-RC.1. Report the exact QBit, QQQ and Windows connector versions. Older QQQ versions are outside scope.

The host must provide authenticated management authorization and the correct tenant/facility context. Native QQQ operations require `printing_admin` and a matching `printing_tenant` session security value. Native device operations require both the current QQQ user session and bound-device proof; a device token alone cannot authorize them. Operator catalog/submission uses `printing_operator` or administration plus native destination/process permissions; it grants no general device administration. `printing_operator` also reads the tenant's print stations, printers and print jobs (read only, every job of the tenant); control history and deletion history require `printing_admin`. See [authorization and controls](docs/OPERATIONS.md#device-controls-and-durable-action-receipts). HTTPS is required for remote deployment; the supplied HTTP demos deliberately bind to loopback.

The UI demonstration uses a fixed mock identity and synthetic data and must remain local. It registers no connector transport routes. RAW ZPL is printer-control input: submit trusted generated labels, not arbitrary untrusted printer commands. Stored documents can contain personal information. See [storage and retention](docs/STORAGE-AND-RETENTION.md) for dedicated bucket boundaries, tenant isolation and the default 365-day policy.

## Report a vulnerability privately

Email security@qrun.io with the affected version or commit, the impact and a reproduction using synthetic data.
Keep credentials, customer data and vulnerability details out of public issues.
The QQQ security team targets an initial response within 24 hours and assessment within 3 business days.

## Supported versions for QQQ 4.3

The 4.3 candidates are for testing. After general availability, the planned 12-month support period
for the QQQ 4.3.x line runs through December 2027. The `release/4.3` branch will receive bug fixes
and security patches, including CVE fixes, without breaking changes. Report the component version
alongside the QQQ version because they are versioned independently.

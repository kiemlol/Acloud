# Local import and full snapshot checks

The preview is covered by host tests only. LocalImportTest uses synthetic document
sources and a real filesystem. It checks nested imports, 300 files in a single
tree, all duplicate policies, ZIP extraction from a queued import, active tree
isolation, interrupted apply, cancellation and incomplete reads, plugin checks,
verified moves with changed sources or destinations and editing 2 MiB of UTF-8.
ManagementTest and PluginTest check full snapshots, failed fourth creation,
three-slot pruning, legacy archive preservation, full replacement, invalid ZIPs,
world locks and aborted restore if the server becomes busy before the swap.

Still unverified on hardware: provider permissions, copy speed, selection and
progress UI, phone storage pressure, editor memory and actual Paper lifecycle.
The following notes describe the prior release.

# Android 0.3.5 verification

The owner explicitly requested building/releasing after automated checks without
an emulator test. No emulator or real-device run is claimed for this revision.

`bash android/test.sh` exercises a real host filesystem: live overlay isolation,
whole plugin directories and nested staged renames, UTF-8/conflict rejection,
plugin JAR validation, active-world lock rejection, operation and text limits,
queue persistence, canceled changes, ZIP extraction/overwrite, archive traversal and expanded-size rejection with unchanged original queue, retained overwritten/deleted data and trash
restore. Interruptions are injected after each operation kind's mutation but
before cursor commit; a reopened workspace must finish idempotently. A multi-step
interruption verifies ordering. Settings synchronization remains marked until
explicitly acknowledged, so a killed process cannot forget to update dashboard
limits. Concurrent saves require one stale-revision rejection. Multi-select moves cover root/nested destinations, overlapping parent/child selection, collisions with an unchanged queue, subtree rejection and interruption recovery. Batch deletion keeps the active tree intact until apply. Literal Unicode
search preserves offsets. Existing relay, session, save/stop and backup tests run.

RestartPlan and UpdateStop tests cover explicit request, consumption once, failed
save/exit, cancellation and save acknowledgements. Production Java compilation
against API 35 checks editor/activity/foreground-service integration. The ARM64
CI build checks DEX channel, package/version, alignment and all host suites before
protected original-key signing and separate publication approval.

Unverified: touch/keyboard/rotation and document-provider behavior on Android,
real foreground service restart with Paper and Java/Bedrock players, vendor power
management and update data retention on physical phones. Lifecycle smoke checks
from 0.3.4 are historical and do not verify this changed implementation.


Official run 51094780649 passed build, original-key signing and separate publication
approval. The production APK has the expected ARM64 launcher, monitor, file manager,
editor and restart classes, no debug flag or test instrumentation, version 0.3.5
and code 15. Its signed payload matches the reviewed unsigned APK. The exact public
APK URL was anonymously downloaded and matched the signed artifact and original
certificate; the fixed stable URL returned the matching code and SHA-256. The
previous code 14 manifest was independently downloaded and matched the preserved
repository copy. These artifact checks do not establish Android UI/lifecycle or
real-player behavior.

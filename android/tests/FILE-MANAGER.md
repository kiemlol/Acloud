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

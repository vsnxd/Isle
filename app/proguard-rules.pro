# Settings are persisted as JSON through generated kotlinx.serialization serializers, which ship
# their own consumer rules. Services and activities are kept by the manifest. Nothing else is
# reached reflectively, so no extra keep rules are required.

# The names of states and kinds of content appear in the service's dump, which is there for bug reports.
-keepnames class app.isle.core.IslandState$*
-keepnames class app.isle.core.ActivityContent$*

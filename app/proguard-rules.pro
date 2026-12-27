# Otozuku ProGuard rules.
# The Shizuku UserService class is loaded by name in a privileged process,
# so it must never be renamed or removed.
-keep class io.github.clovercmd.otozuku.shizuku.ShellUserService { *; }
-keep class io.github.clovercmd.otozuku.IShizukuShell { *; }
-keep class io.github.clovercmd.otozuku.IShizukuShell$Stub { *; }

# R8's rules for the release build. The libraries that need something kept (Room, Firebase, Credential Manager, OkHttp,
# Media3, lifecycle) bring their own rules; the app itself makes nothing by its name.

# Names stay as they are: the app's code is no secret, a crash report or an error message stays readable without a
# mapping file for every release, and nothing that goes by a name can break. The speed comes from the optimizing, which
# this leaves on.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable

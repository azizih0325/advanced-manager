# Native methods
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# XML-inflated action view from menu_file_list.xml
-keep class com.wisso.wizefiles.ui.FixQueryChangeSearchView { *; }

# JNI hard references
-keep class com.wisso.wizefiles.provider.common.ByteString { *; }

# JNI-created / JNI-accessed syscall bridge models
-keep class com.wisso.wizefiles.provider.os.syscall.SyscallException { *; }
-keep class com.wisso.wizefiles.provider.os.syscall.Int32Ref { *; }
-keep class com.wisso.wizefiles.provider.os.syscall.StructDirent { *; }
-keep class com.wisso.wizefiles.provider.os.syscall.StructGroup { *; }
-keep class com.wisso.wizefiles.provider.os.syscall.StructInotifyEvent { *; }
-keep class com.wisso.wizefiles.provider.os.syscall.StructMntent { *; }
-keep class com.wisso.wizefiles.provider.os.syscall.StructPasswd { *; }
-keep class com.wisso.wizefiles.provider.os.syscall.StructStat { *; }
-keep class com.wisso.wizefiles.provider.os.syscall.StructTimespec { *; }

# For Class.getEnumConstants()
-keepclassmembers enum * {
    public static **[] values();
}

# Keep Parcelable class names stable
-keepnames class com.wisso.wizefiles.** implements android.os.Parcelable

# Apache FtpServer / Apache MINA reflective constructor lookup
-keepclassmembers class * implements org.apache.mina.core.service.IoProcessor {
    public <init>(java.util.concurrent.ExecutorService);
    public <init>(java.util.concurrent.Executor);
    public <init>();
}

# Bouncy Castle provider registration / algorithm lookup
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }

# Firebase and ML Kit discover component registrars by manifest-declared class name.
-keep,allowoptimization class * implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}

# SMBJ
-dontwarn javax.el.**
-dontwarn org.ietf.jgss.**
-dontwarn sun.security.x509.X509Key

# SMBJ-RPC
-dontwarn java.rmi.UnmarshalException
# LibVLC resolves its Java bridge from native code.
-keep class org.videolan.libvlc.** { *; }

# Vendored libarchive JNI wrapper
-keep class com.wisso.libarchive.** { *; }
# gomobile's generated Java bridge is entered from JNI.
-keep class go.** { *; }
-keep class org.rclone.gomobile.** { *; }


# Pdfium Android native bridge used by the internal PDF reader.
-keep class com.shockwave.** { *; }


# AGP 9 / R8 full mode may strip library R fields that app code reads directly
# (e.g. com.google.android.material.R.attr.colorPrimary in BreadcrumbLayout,
# androidx.appcompat.R.attr.* in adapters), causing NoSuchFieldError at runtime
# when XML layouts are inflated. Keep all R inner-class int/array fields.
-keepclassmembers class **.R$* {
    public static final int *;
    public static final int[] *;
}
# keepclassmembers alone is not enough in R8 full mode (AGP 9 default):
# the R$* classes themselves can be shrunk to empty shells (class_data_off=0,
# zero defined fields) while field references remain in reflectively
# inflated views, causing NoSuchFieldError (e.g. colorPrimary read by
# BreadcrumbLayout). Verified by dex inspection of build 8eb6e5e:
# Lms9 (Material R$attr) defined ZERO fields. Keep the classes too.
-keep class **.R$* { *; }

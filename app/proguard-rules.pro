# 开源应用：保留自身全部类（含按 .name 持久化的枚举
# GamepadCommand/PageLayout/GestureType/VideoApp），便于用户反馈崩溃堆栈定位；
# R8 仍会裁剪未用到的第三方库代码与资源。
-keep class com.shortvideocontrol.** { *; }
-keepattributes *Annotation*,SourceFile,LineNumberTable

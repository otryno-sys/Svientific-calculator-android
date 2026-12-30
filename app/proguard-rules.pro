# Regole ProGuard / R8 per Calcolatrice Scientifica (v1.0.0)
# Mantiene i nomi del ViewModel creato via reflection dal ViewModelProvider e conserva
# la risorsa pi_100000.txt letta tramite ClassLoader da PiResourceLoader.

-keep class io.github.otrynosys.calcolatrice.ui.CalculatorViewModel { *; }
-keep class io.github.otrynosys.calcolatrice.scientific.PiResourceLoader { *; }
-keepattributes SourceFile,LineNumberTable

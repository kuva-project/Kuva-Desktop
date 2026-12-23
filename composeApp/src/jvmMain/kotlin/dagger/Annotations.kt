package dagger
@Target(AnnotationTarget.CLASS)
annotation class Module
@Target(AnnotationTarget.CLASS)
annotation class InstallIn(vararg val component: kotlin.reflect.KClass<*>)
@Target(AnnotationTarget.FUNCTION)
annotation class Provides
@Target(AnnotationTarget.FUNCTION)
annotation class Binds

package com.alkisstam.sidebar

import android.util.Log

object FreeformTaskCommand {
    @JvmStatic
    fun main(args: Array<String>) {
        try {
            run(args)
        } catch (e: Exception) {
            Log.e("Fuwari", "Freeform task command failed", e)
            throw e
        }
    }

    private fun taskToken(taskId: Int): Any {
        val managerClass = Class.forName("android.app.ActivityTaskManager")
        val manager = managerClass.getMethod("getInstance").invoke(null)
        val tasks = managerClass.getMethod("getTasks", Int::class.javaPrimitiveType).invoke(manager, 100) as List<*>
        val task = tasks.firstOrNull { it != null && it.javaClass.getField("taskId").getInt(it) == taskId }
            ?: error("Task not found: $taskId")
        val configuration = task.javaClass.getField("configuration").get(task)
        val windowConfiguration = configuration.javaClass.getMethod("getWindowConfiguration").invoke(configuration)
        val windowingMode = windowConfiguration.javaClass.getMethod("getWindowingMode").invoke(windowConfiguration) as Int
        require(windowingMode == 5) { "Task $taskId is not freeform (windowingMode=$windowingMode)" }
        Log.i("Fuwari", "taskId=$taskId windowingMode=$windowingMode")
        return task.javaClass.getField("token").get(task) ?: error("Task token unavailable: $taskId")
    }

    private fun invoke(target: Any, methodName: String, vararg args: Any): Any? {
        val method = target.javaClass.methods.firstOrNull { it.name == methodName && it.parameterTypes.size == args.size }
            ?: error("Method unavailable: ${target.javaClass.name}.$methodName")
        return method.invoke(target, *args)
    }

    private fun run(args: Array<String>) {
        if (args.size != 2) error("Usage: <pin|unpin|front|hide|show> <taskId>")
        val action = args[0]
        require(action in setOf("pin", "unpin", "front", "hide", "show")) { "Unknown action: $action" }
        val taskId = args[1].toInt()
        val uid = android.os.Process.myUid()
        Log.i("Fuwari", "action=$action taskId=$taskId uid=$uid")
        val transaction = Class.forName("android.window.WindowContainerTransaction").getDeclaredConstructor().newInstance()
        val token = taskToken(taskId)
        when (action) {
            "pin" -> { invoke(transaction, "setAlwaysOnTop", token, true); invoke(transaction, "reorder", token, true) }
            "unpin" -> invoke(transaction, "setAlwaysOnTop", token, false)
            "front" -> invoke(transaction, "reorder", token, true)
            "hide" -> invoke(transaction, "setHidden", token, true)
            "show" -> {
                invoke(transaction, "setHidden", token, false)
                invoke(transaction, "setAlwaysOnTop", token, true)
                invoke(transaction, "reorder", token, true)
            }
        }
        Class.forName("android.window.WindowOrganizer").getDeclaredConstructor().newInstance()
            .let { invoke(it, "applyTransaction", transaction) }
        println("Fuwari: action=$action taskId=$taskId applied")
    }
}

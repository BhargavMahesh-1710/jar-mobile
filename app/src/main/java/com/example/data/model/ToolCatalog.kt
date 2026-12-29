package com.example.data.model

object ToolCatalog {
    val tools: List<ToolSchema> = listOf(
        ToolSchema(
            toolId = "device.battery",
            title = "Battery Telemetry",
            description = "Reads real BatteryManager charge level, charging state, voltage, health, and thermal reading.",
            riskLevel = RiskLevel.LOW,
            exampleDirective = "what is my battery?",
            category = "Device"
        ),
        ToolSchema(
            toolId = "device.volume",
            title = "Master Audio Control",
            description = "Adjusts Android media volume to an exact percentage, relative step, or mute/unmute via AudioManager.",
            riskLevel = RiskLevel.LOW,
            exampleDirective = "set volume to 50%",
            category = "Device"
        ),
        ToolSchema(
            toolId = "device.brightness",
            title = "Display Brightness",
            description = "Updates in-app window brightness immediately or system brightness when WRITE_SETTINGS is granted.",
            riskLevel = RiskLevel.MEDIUM,
            exampleDirective = "set brightness to 70%",
            category = "Device"
        ),
        ToolSchema(
            toolId = "device.flashlight",
            title = "Torch Control",
            description = "Toggles the device rear camera torch using CameraManager without opening a camera preview.",
            riskLevel = RiskLevel.LOW,
            exampleDirective = "turn flashlight on",
            category = "Device"
        ),
        ToolSchema(
            toolId = "device.telemetry",
            title = "System Diagnostics",
            description = "Inspects live RAM usage, storage capacity, network transport, model, and OS version.",
            riskLevel = RiskLevel.LOW,
            exampleDirective = "system status report",
            category = "Device"
        ),
        ToolSchema(
            toolId = "app.launch",
            title = "Native App Launcher",
            description = "Opens Chrome/browser, camera, calculator, clock/alarm, dialer, settings, or the Ops Notes workspace.",
            riskLevel = RiskLevel.LOW,
            exampleDirective = "open chrome",
            category = "Launcher"
        ),
        ToolSchema(
            toolId = "media.play_youtube",
            title = "YouTube Media Launch",
            description = "Resolves song or video queries and launches YouTube via native intent with web fallback.",
            riskLevel = RiskLevel.LOW,
            exampleDirective = "play a telugu song",
            category = "Media"
        ),
        ToolSchema(
            toolId = "browser.search",
            title = "Web Search & Synthesis",
            description = "Synthesizes a concise Gemini answer with a one-tap cited web search card.",
            riskLevel = RiskLevel.LOW,
            exampleDirective = "search web for AI",
            category = "AI"
        ),
        ToolSchema(
            toolId = "device.snapshot",
            title = "HUD Snapshot Share",
            description = "Captures an in-app HUD status snapshot card and opens the Android share sheet.",
            riskLevel = RiskLevel.MEDIUM,
            exampleDirective = "take screenshot",
            category = "Device"
        ),
        ToolSchema(
            toolId = "memory.save",
            title = "Memory Commit",
            description = "Saves operator preferences and facts to cloud-synced Firestore operator memory.",
            riskLevel = RiskLevel.LOW,
            exampleDirective = "remember I prefer concise replies",
            category = "Memory"
        ),
        ToolSchema(
            toolId = "system.delete_protected",
            title = "Protected Action Guard",
            description = "Demonstrates the Tier 3 Security Gatekeeper halting destructive actions behind a confirmation token.",
            riskLevel = RiskLevel.HIGH,
            exampleDirective = "delete system file",
            category = "Security"
        ),
        ToolSchema(
            toolId = "memory.clear_all",
            title = "Clear Operator Memory",
            description = "Deletes all stored operator memory entries after explicit Tier 3 cryptographic confirmation.",
            riskLevel = RiskLevel.HIGH,
            exampleDirective = "clear all memory",
            category = "Security"
        ),
        ToolSchema(
            toolId = "ai.reasoning",
            title = "Gemini Reasoning Engine",
            description = "Routes open-ended questions, planning, and multimodal photo analysis to Firebase AI Logic.",
            riskLevel = RiskLevel.LOW,
            exampleDirective = "explain how neural networks learn",
            category = "AI"
        )
    )

    val demoDirectives: List<String> = listOf(
        "what is my battery?",
        "set volume to 50%",
        "open chrome",
        "play a telugu song",
        "open notepad",
        "search web for AI",
        "take screenshot",
        "delete system file"
    )

    val starterTasks: List<Triple<String, String, String>> = listOf(
        Triple("Battery Check", "what is my battery?", "Quick Status"),
        Triple("Demo Media Mode", "set volume to 50%", "One Tap"),
        Triple("Play Telugu Hits", "play a telugu song", "Media"),
        Triple("AI Research Brief", "search web for AI", "Knowledge"),
        Triple("Gatekeeper Drill", "delete system file", "Security Demo")
    )
}

package com.example.domain.model

enum class ServerModeChoice {
    UNDECIDED,
    PERSONAL_SERVER,
    DIRECT_DEVICE,
}

data class ServerConnectionConfig(
    val modeChoice: ServerModeChoice = ServerModeChoice.UNDECIDED,
    val sshHost: String = "",
    val sshPort: Int = 22,
    val sshUsername: String = "root",
    val sshPassword: String = "",
    val remoteProxyDeployed: Boolean = false,
    val remoteOsSummary: String = "",
    val remoteIpCountry: String = "",
    val lastConfiguredMillis: Long = 0L,
) {
    val hasChosenMode: Boolean
        get() = modeChoice != ServerModeChoice.UNDECIDED

    val isPersonalServerEnabled: Boolean
        get() = modeChoice == ServerModeChoice.PERSONAL_SERVER

    val hasValidCredentials: Boolean
        get() = sshHost.isNotBlank() && sshPort in 1..65535 && sshUsername.isNotBlank() && sshPassword.isNotBlank()
}

data class ServerStatusSnapshot(
    val modeChoice: ServerModeChoice = ServerModeChoice.UNDECIDED,
    val isConnecting: Boolean = false,
    val isTunnelActive: Boolean = false,
    val localTunnelPort: Int = 0,
    val currentStepTitle: String = "",
    val progressLogs: List<String> = emptyList(),
    val statusDetail: String = "اتصال مستقیم گوشی (بدون سرور شخصی)",
    val remoteIpCountry: String = "",
    val lastError: String? = null,
)

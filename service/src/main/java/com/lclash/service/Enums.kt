package com.lclash.service

enum class QuickAction {
    STOP,
    START,
    TOGGLE,
}

enum class BroadcastAction {
    VPN_START_REQUESTED,
    VPN_REVOKED,
}

enum class AccessControlMode(val wireValue: String) {
    ACCEPT_SELECTED("acceptSelected"),
    REJECT_SELECTED("rejectSelected");

    companion object {
        fun fromWire(value: String?): AccessControlMode =
            entries.firstOrNull { it.wireValue == value } ?: ACCEPT_SELECTED
    }
}

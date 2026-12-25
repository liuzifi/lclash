package com.lclash.service.models

import com.lclash.service.AccessControlMode
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

data class AccessControlProps(
    val enable: Boolean = false,
    val mode: AccessControlMode = AccessControlMode.ACCEPT_SELECTED,
    val acceptList: List<String> = emptyList(),
    val rejectList: List<String> = emptyList(),
)

data class VpnOptions(
    val enable: Boolean = true,
    val port: Int = 7890,
    val ipv6: Boolean = false,
    val dnsHijacking: Boolean = true,
    val accessControlProps: AccessControlProps = AccessControlProps(),
    val allowBypass: Boolean = false,
    val systemProxy: Boolean = true,
    val bypassDomain: List<String> = DEFAULT_BYPASS_DOMAIN,
    val stack: String = "mixed",
    val routeAddress: List<String> = DEFAULT_ROUTE_ADDRESS,
    val excludeSelfFromVpn: Boolean = false,
) {
    companion object {
        val DEFAULT_BYPASS_DOMAIN = listOf(
            "localhost",
            "*.local",
            "127.0.0.1",
            "10.0.0.0/8",
            "172.16.0.0/12",
            "192.168.0.0/16",
        )
        val DEFAULT_ROUTE_ADDRESS = listOf("0.0.0.0/0", "::/0")
    }
}

data class CIDR(
    val address: InetAddress,
    val prefixLength: Int,
)

fun VpnOptions.getIpv4RouteAddress(): List<CIDR> = routeAddress
    .map { it.toCIDR() }
    .filter { it.address is Inet4Address }

fun VpnOptions.getIpv6RouteAddress(): List<CIDR> = routeAddress
    .map { it.toCIDR() }
    .filter { it.address is Inet6Address }

fun String.toCIDR(): CIDR {
    val parts = split("/")
    require(parts.size == 2) { "Invalid CIDR format: $this" }
    val ipAddress = parts[0]
    val prefixLength = parts[1].toIntOrNull()
        ?: throw IllegalArgumentException("Invalid prefix length: ${parts[1]}")
    val address = InetAddress.getByName(ipAddress)
    val maxPrefix = if (address.address.size == 4) 32 else 128
    require(prefixLength in 0..maxPrefix) {
        "Invalid prefix length $prefixLength for $ipAddress"
    }
    return CIDR(address, prefixLength)
}

package com.archprobe.gateway

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class ArchProbeGatewayApplication

fun main(args: Array<String>) {
    runApplication<ArchProbeGatewayApplication>(*args)
}

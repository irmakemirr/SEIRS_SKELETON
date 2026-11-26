package com.seirs.rkb

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class RkbApplication

fun main(args: Array<String>) {
    runApplication<RkbApplication>(*args)
}

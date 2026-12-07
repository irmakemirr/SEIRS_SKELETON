package com.seirs.radarsim

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.http.CacheControl
import org.springframework.web.server.WebFilter

@SpringBootApplication
@ConfigurationPropertiesScan
class RadarSimulatorApplication {
    @Bean
    fun welcomePageCacheControl(): WebFilter = WebFilter { exchange, chain ->
        if (exchange.request.path.pathWithinApplication().value() == "/") {
            exchange.response.headers.setCacheControl(CacheControl.noStore())
        }
        chain.filter(exchange)
    }
}

fun main(args: Array<String>) {
    runApplication<RadarSimulatorApplication>(*args)
}

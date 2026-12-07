package com.seirs.radar.records.persistence

import org.springframework.context.annotation.Configuration
import org.springframework.data.mongodb.config.EnableReactiveMongoAuditing

@Configuration(proxyBeanMethods = false)
@EnableReactiveMongoAuditing
class MongoConfig

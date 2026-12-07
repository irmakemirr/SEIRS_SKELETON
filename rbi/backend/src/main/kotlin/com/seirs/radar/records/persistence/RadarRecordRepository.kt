package com.seirs.radar.records.persistence

import org.bson.types.ObjectId
import org.springframework.data.repository.kotlin.CoroutineCrudRepository

interface RadarRecordRepository : CoroutineCrudRepository<RadarRecordDocument, ObjectId>

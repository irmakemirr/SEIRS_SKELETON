package com.seirs.radar.records.persistence

import com.seirs.radar.records.application.RadarMessage
import org.bson.types.ObjectId
import org.springframework.data.annotation.Id
import org.springframework.data.annotation.LastModifiedDate
import org.springframework.data.annotation.TypeAlias
import org.springframework.data.mongodb.core.index.CompoundIndex
import org.springframework.data.mongodb.core.mapping.Document
import java.time.Instant

const val RADAR_RECORDS_COLLECTION = "radar_records"

/** Pagination sıralaması (actionTime DESC, _id DESC) için tek indeks. Filtre indeksleri bilinçli olarak yok. */
@Document(RADAR_RECORDS_COLLECTION)
@TypeAlias("com.seirs.radar.data.RadarRecordDocument")
@CompoundIndex(name = "actionTime_desc_id_desc", def = "{'actionTime': -1, '_id': -1}")
data class RadarRecordDocument(
    @Id val id: ObjectId? = null,
    val message: RadarMessage,
    val actionTime: Instant,
    @LastModifiedDate val lastUpdated: Instant? = null,
)

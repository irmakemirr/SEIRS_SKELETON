package com.seirs.common.autoconfigure

import com.seirs.common.web.CommonApiExceptionHandler
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.context.annotation.Bean

/** :common bağımlılığı olan web uygulamalarına ortak hata yönetimini otomatik ekler. */
@AutoConfiguration
@ConditionalOnWebApplication
class CommonWebAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    fun commonApiExceptionHandler(): CommonApiExceptionHandler = CommonApiExceptionHandler()
}

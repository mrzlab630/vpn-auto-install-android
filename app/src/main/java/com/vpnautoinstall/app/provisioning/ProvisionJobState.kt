package com.vpnautoinstall.app.provisioning

import com.vpnautoinstall.app.config.AppConfig.Provisioning

enum class ProvisionJobState(val step: Int, val title: String) {
    CREATED(1, "Заказ сохранён"),
    PURCHASING(1, "Создание VPS"),
    INSTANCE_PERSISTED(2, "VPS сохранён"),
    POLLING(2, "Запуск сервера"),
    DNS_WAIT(3, "Настройка DNS"),
    SSH_WAIT(4, "Подключение SSH"),
    DEPLOYING(5, "Установка VPN"),
    DONE(Provisioning.PROGRESS_MAX, "VPN установлен"),
    FAILED(Provisioning.PROGRESS_MAX, "Ошибка установки"),
    CANCELLED(Provisioning.PROGRESS_MAX, "Отменено"),
}

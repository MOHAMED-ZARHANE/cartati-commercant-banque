package com.bankati.acquirer.client;

import java.util.UUID;

import org.springframework.boot.context.properties.ConfigurationProperties;

import com.fasterxml.jackson.annotation.JsonProperty;

/** Le commerçant, tel que le switch le reçoit. Les valeurs viennent de application.yml. */
@ConfigurationProperties("bankati.merchant")
public record SwitchMerchant(@JsonProperty("merchantId") UUID id, String name, String country) {
}

package com.demo.log.common;

import java.math.BigDecimal;

public record Order(long id, String sku, BigDecimal amount) {
}

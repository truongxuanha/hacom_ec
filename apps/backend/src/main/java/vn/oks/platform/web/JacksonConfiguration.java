package vn.oks.platform.web;

import java.math.BigDecimal;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JacksonModule;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.deser.std.StdDeserializer;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.StdSerializer;
import vn.oks.shared.money.Money;

/** JSON form of shared value types. Boot adds every {@link JacksonModule} bean to the application's mapper. */
@Configuration(proxyBeanMethods = false)
class JacksonConfiguration {

    @Bean
    JacksonModule moneyJacksonModule() {
        return new SimpleModule("oks-money")
                .addSerializer(Money.class, new MoneySerializer())
                .addDeserializer(Money.class, new MoneyDeserializer());
    }

    /** The amount is a string, because a JSON number loses precision in JavaScript. */
    private static final class MoneySerializer extends StdSerializer<Money> {

        MoneySerializer() {
            super(Money.class);
        }

        @Override
        public void serialize(Money value, JsonGenerator generator, SerializationContext context) {
            generator.writeStartObject(value);
            generator.writeStringProperty("amount", value.amount().toPlainString());
            generator.writeStringProperty("currency", value.currency());
            generator.writeEndObject();
        }
    }

    private static final class MoneyDeserializer extends StdDeserializer<Money> {

        /** No sign and no exponent: {@code "1E+999999999"} would expand to a gigabyte of digits when written back. */
        private static final Pattern PLAIN_DECIMAL = Pattern.compile("[0-9]+(\\.[0-9]+)?");

        /** Far above any real amount; parsing a number with millions of digits is slow. */
        private static final int MAX_AMOUNT_LENGTH = 40;

        MoneyDeserializer() {
            super(Money.class);
        }

        @Override
        public Money deserialize(JsonParser parser, DeserializationContext context) {
            JsonNode node = context.readTree(parser);
            JsonNode amount = node.path("amount");
            JsonNode currency = node.path("currency");
            if (amount.isString() && currency.isString()) {
                String digits = amount.stringValue();
                if (digits.length() <= MAX_AMOUNT_LENGTH
                        && PLAIN_DECIMAL.matcher(digits).matches()) {
                    try {
                        return new Money(new BigDecimal(digits), currency.stringValue());
                    } catch (IllegalArgumentException e) {
                        return context.reportInputMismatch(Money.class, "Invalid money: currency code is not valid");
                    }
                }
            }
            return context.reportInputMismatch(
                    Money.class, "Invalid money: expected a plain decimal string amount and a currency code");
        }
    }
}

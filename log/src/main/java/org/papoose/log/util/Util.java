// SPDX-FileCopyrightText: the original author or authors
// SPDX-License-Identifier: Apache-2.0

package org.papoose.log.util;

import java.util.concurrent.TimeUnit;

/** Converts framework property values to typed values. */
public class Util {
    /**
     * Returns a property value as an {@code int}. This method parses a {@code String} or other
     * object from its string form.
     *
     * @param property the property value, or {@code null}
     * @param defaultValue the value to return if the property is {@code null} or is not a number
     * @return the property value as an {@code int}, or {@code defaultValue}
     */
    public static int parseInt(Object property, int defaultValue) {
        try {
            if (property instanceof String) {
                return Integer.parseInt((String) property);
            }
            if (property instanceof Integer) {
                return (Integer) property;
            }
            if (property instanceof Long) {
                return ((Long) property).intValue();
            }
            if (property != null) {
                return Integer.parseInt(property.toString());
            }
        } catch (NumberFormatException ignore) {
            // The property is not a number. The method returns the default value.
        }

        return defaultValue;
    }

    /**
     * Returns a property value as a {@link TimeUnit}. A {@code String} or other object must hold
     * the name of a {@code TimeUnit} constant.
     *
     * @param property the property value, or {@code null}
     * @param defaultValue the value to return if the property is {@code null} or is not a {@code
     *     TimeUnit} name
     * @return the property value as a {@code TimeUnit}, or {@code defaultValue}
     */
    public static TimeUnit parseTimeUnit(Object property, TimeUnit defaultValue) {
        try {
            if (property instanceof String) {
                return TimeUnit.valueOf((String) property);
            }
            if (property instanceof TimeUnit) {
                return (TimeUnit) property;
            }
            if (property != null) {
                return TimeUnit.valueOf(property.toString());
            }
        } catch (IllegalArgumentException ignore) {
            // The property is not a time unit name. The method returns the default value.
        }

        return defaultValue;
    }

    private Util() {}
}

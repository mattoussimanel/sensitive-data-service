package com.linagora.sensitivedata.api;

/** A query parameter has an invalid value. Only the parameter name is reported. */
public class InvalidParameterException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String parameter;

    public InvalidParameterException(final String parameter) {
        super("Invalid value for parameter '" + parameter + "'");
        this.parameter = parameter;
    }

    public String parameter() {
        return parameter;
    }
}

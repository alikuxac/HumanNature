package com.alikuxac.humannature.api.consumption;

@FunctionalInterface
public interface IOvereatingPolicy {
    boolean exempt(ConsumptionContext context);
}

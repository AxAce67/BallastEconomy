package sh.aki.ballast.core.land;

import sh.aki.ballast.core.Money;

/** Land up for sale, with where it is so buyers on other servers can find it. */
public record Sale(Claim claim, Money price, long since) {
}

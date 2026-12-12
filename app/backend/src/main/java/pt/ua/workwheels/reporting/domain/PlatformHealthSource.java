package pt.ua.workwheels.reporting.domain;

/** Never throws; an error or a slow answer is {@link PlatformHealth#UNKNOWN}. */
public interface PlatformHealthSource {
    PlatformHealth current();
}

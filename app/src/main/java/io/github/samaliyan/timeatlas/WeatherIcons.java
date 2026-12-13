package io.github.samaliyan.timeatlas;

/** Condition → vector icon (res/drawable/wx_*.xml), used by the app and the widget. */
final class WeatherIcons {
    private WeatherIcons() { }

    static int of(Weather.Sky sky, boolean day) {
        switch (sky) {
            case CLEAR: return day ? R.drawable.wx_clear_day : R.drawable.wx_clear_night;
            case PARTLY: return day ? R.drawable.wx_partly_day : R.drawable.wx_partly_night;
            case CLOUDY: return R.drawable.wx_cloudy;
            case FOG: return R.drawable.wx_fog;
            case RAIN: return R.drawable.wx_rain;
            case SNOW: return R.drawable.wx_snow;
            default: return R.drawable.wx_thunder;
        }
    }
}

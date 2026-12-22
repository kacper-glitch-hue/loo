package pl.logowanie.auth;

import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.filter.AbstractFilter;

import java.util.regex.Pattern;

/** Usuwa z konsoli i latest.log wpisy z hasłami ("issued server command"). */
public final class PasswordLogFilter extends AbstractFilter {
    private static final Pattern SECRET = Pattern.compile(
            "issued server command: /(logowanie:)?(login|l|zaloguj|register|reg|zarejestruj|zmienhaslo|changepw)\\b",
            Pattern.CASE_INSENSITIVE);

    @Override
    public Result filter(LogEvent event) {
        String message = event.getMessage().getFormattedMessage();
        return message != null && SECRET.matcher(message).find() ? Result.DENY : Result.NEUTRAL;
    }
}

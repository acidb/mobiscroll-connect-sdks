using System.Text.Json;

namespace Mobiscroll.Connect.Exceptions;

public sealed class ValidationException : MobiscrollConnectException
{
    /// <summary>Raw validation detail payload returned by the API, if any.</summary>
    public JsonElement? Details { get; }

    /// <summary>
    /// The API's error code when the response has one as a string, otherwise <c>null</c>: for a recurrence rule
    /// <c>"recurrence_invalid"</c> (it breaks RFC 5545) or <c>"recurrence_unsupported"</c> (the calendar provider cannot
    /// store it exactly). <see cref="Exception.Message"/> stays the API's message. Available from version 1.8.0.
    /// </summary>
    public string? Reason { get; }

    public ValidationException(string message, JsonElement? details = null)
        : this(message, details, null)
    {
    }

    /// <summary>Creates the exception with the API's error code as <see cref="Reason"/>.</summary>
    public ValidationException(string message, JsonElement? details, string? reason)
        : base(message, "VALIDATION_ERROR")
    {
        Details = details;
        Reason = reason;
    }
}

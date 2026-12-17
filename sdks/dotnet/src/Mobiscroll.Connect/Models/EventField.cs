namespace Mobiscroll.Connect.Models;

/// <summary>
/// A field of an event that an update can remove, named in <see cref="EventUpdateData.Clear"/>.
/// The API removes the value of the title, description, location, attendees and custom data, sets the availability back to
/// <c>"busy"</c>, the privacy to the calendar provider's default and the status to <c>"confirmed"</c>, and removes the
/// conference link on Google, Apple and CalDAV (Microsoft keeps its online meeting).
/// </summary>
public enum EventField
{
    Title,
    Description,
    Location,
    Attendees,
    Custom,
    Availability,
    Privacy,
    Status,
    Conference,
}

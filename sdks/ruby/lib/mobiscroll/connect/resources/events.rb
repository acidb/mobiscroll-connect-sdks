# frozen_string_literal: true

require 'json'

module Mobiscroll
  module Connect
    module Resources
      class Events
        def initialize(_config, api_client)
          @api_client = api_client
        end

        # The wire (camelCase) spelling of an optional field is accepted too, as the Python SDK does.
        WIRE_KEYS = {
          allDay: :all_day, recurringEventId: :recurring_event_id, updateMode: :update_mode,
          conferenceData: :conference_data
        }.freeze

        # The snake_case spelling of a `recurrence` Hash key and the API's name for it.
        RECURRENCE_WIRE_KEYS = {
          'by_day' => 'byDay', 'by_month_day' => 'byMonthDay', 'by_month' => 'byMonth',
          'by_set_pos' => 'bySetPos', 'week_start' => 'weekStart'
        }.freeze

        # Lists calendar events.
        #
        # `single_events` (default true) expands recurring events into occurrences; false returns the
        # series masters. `include_cancelled` (default false) also returns the deleted occurrences of
        # series that still exist, as events with `status` 'cancelled', with `single_events: true`;
        # it is ignored with `single_events: false` and applies to the normal list and to `event_ids`.
        #
        # `event_ids` returns only the given events: a Hash of event id Arrays per provider and
        # calendar id, such as { 'google' => { 'ana@example.com' => ['abc123'] } }, JSON-encoded into
        # the `eventIds` query parameter like `calendar_ids`. It is sent whenever it is not nil, an
        # empty Hash included (sent as `{}`, which the server rejects with a 400, never as an
        # unfiltered list). At most 40 ids per request (more raises ValidationError). It cannot be
        # combined with `calendar_ids` (ValidationError) and is not available with the `free-busy`
        # scope (HTTP 403, AuthenticationError).
        #
        # With `single_events: false`, each series master or single event comes back (never an occurrence,
        # modified or not), in the order of the ids, without a time window. With `single_events: true`
        # (default), each id returns what the list returns for it inside `start` and `end`: the
        # occurrences of a series, never its master, or a single event when it overlaps the window.
        # Missing or deleted ids are left out, without an error.
        #
        # A `next_page_token` from such a request is only valid with the same `event_ids`,
        # `single_events`, `include_cancelled`, `start` and `end` (anything else raises
        # ValidationError).
        #
        # A series master (with `single_events: false`) has `recurrence`, an EventRecurrence, from
        # version 1.8.0; occurrences and single events have nil.
        #
        # Returns an EventsListResponse: the events of this page, `page_size`, `next_page_token` when
        # more events follow, and `info` when set.
        #
        #   result = client.events.list(
        #     event_ids: { 'google' => { 'ana@example.com' => %w[abc123 def456] } },
        #     single_events: false
        #   )
        def list(start: nil, end: nil, calendar_ids: nil, page_size: nil,
                 next_page_token: nil, single_events: nil, include_cancelled: nil, event_ids: nil)
          end_time = binding.local_variable_get(:end)
          query = {}
          query['start'] = start if start
          query['end'] = end_time if end_time
          query['pageSize'] = page_size if page_size
          query['nextPageToken'] = next_page_token if next_page_token
          query['singleEvents'] = single_events.to_s unless single_events.nil?
          query['includeCancelled'] = include_cancelled.to_s unless include_cancelled.nil?

          if calendar_ids && !calendar_ids.empty?
            wire = calendar_ids.transform_keys(&:to_s)
            query['calendarIds'] = JSON.generate(wire)
          end

          # Never dropped when empty: the server answers 400, where dropping it would list every event.
          query['eventIds'] = JSON.generate(event_ids.transform_keys(&:to_s)) unless event_ids.nil?

          parsed = @api_client.get('/events', query: query)
          EventsListResponse.from_h(parsed)
        end

        # Creates an event.
        #
        # `recurrence` creates a recurring series: a RecurrenceRule, an EventRecurrence, or a Hash with
        # the API's field names (`byDay`, `bySetPos`, `weekStart`, ...) or their snake_case forms
        # (`by_day`, `by_set_pos`, `week_start`, ...), String or Symbol keys. When a Hash has both
        # forms of a field, the API's name wins. `week_start` and `by_set_pos` are available from
        # version 1.8.0. The returned master has `recurrence`.
        #
        #   client.events.create(
        #     provider: 'google', calendar_id: 'primary', title: 'Review',
        #     start: '2027-03-09T10:00:00Z', end: '2027-03-09T11:00:00Z',
        #     recurrence: { frequency: 'MONTHLY', by_day: %w[2TU], week_start: 'SU', count: 6 }
        #   )
        def create(provider:, calendar_id:, title:, start:, end:, **opts)
          end_time = binding.local_variable_get(:end)
          body = build_event_body(opts.merge(
                                    provider: provider,
                                    calendar_id: calendar_id,
                                    title: title,
                                    start: start,
                                    end: end_time
                                  ))
          parsed = @api_client.post('/event', body: JSON.generate(body))
          CalendarEvent.from_h(parsed)
        end

        # Updates an event.
        #
        # A keyword that is left out keeps its value. A keyword passed as `nil` is sent as JSON `null`
        # and removes the value of `title`, `description`, `location`, `attendees`, `custom` and
        # `conference`, and resets `availability`, `privacy` and `status` to the provider's default
        # (Outlook keeps an online meeting, see the API reference). `start`, `end` and `all_day` passed
        # as `nil` count as left out.
        #
        # `recurrence` replaces the whole rule of a series; a changed rule keeps the exceptions that
        # still fall on it. Leave the keyword out, or pass `recurrence: nil`, to keep the rule; an
        # update cannot turn a series into a single event (delete the series and create the event
        # again). A recurrence returned by the API (EventRecurrence) can be sent back, and a Hash
        # takes the same keys as in #create.
        #
        # For an occurrence (`event_id`) of the series `recurring_event_id`, `update_mode` is 'this'
        # (the occurrence), 'all' (the whole series) or 'following': the series is split, the
        # occurrences from this one on become a new series with a new ID, and the returned event is
        # that new series.
        def update(provider:, calendar_id:, event_id:, **opts)
          body = build_event_body(opts.merge(
                                    provider: provider,
                                    calendar_id: calendar_id,
                                    event_id: event_id
                                  ))
          parsed = @api_client.put('/event', body: JSON.generate(body))
          CalendarEvent.from_h(parsed)
        end

        def delete(provider:, calendar_id:, event_id:, recurring_event_id: nil, delete_mode: nil)
          query = {
            'provider' => provider,
            'calendarId' => calendar_id,
            'eventId' => event_id
          }
          query['recurringEventId'] = recurring_event_id if recurring_event_id
          query['deleteMode'] = delete_mode if delete_mode

          @api_client.delete('/event', query: query)
          nil
        end

        private

        def build_event_body(params)
          params = params.to_h { |key, value| [WIRE_KEYS.fetch(key.to_sym, key.to_sym), value] }
          body = {}
          body['provider'] = params[:provider] if params.key?(:provider)
          body['calendarId'] = params[:calendar_id] if params.key?(:calendar_id)
          body['eventId'] = params[:event_id] if params.key?(:event_id)
          body['title'] = params[:title] if params.key?(:title)
          body['start'] = params[:start] if params.key?(:start)
          body['end'] = params[:end] if params.key?(:end)
          body['allDay'] = params[:all_day] if params.key?(:all_day)
          body['description'] = params[:description] if params.key?(:description)
          body['location'] = params[:location] if params.key?(:location)
          body['recurringEventId'] = params[:recurring_event_id] if params.key?(:recurring_event_id)
          body['updateMode'] = params[:update_mode] if params.key?(:update_mode)
          body['availability'] = params[:availability] if params.key?(:availability)
          body['privacy'] = params[:privacy] if params.key?(:privacy)
          body['status'] = params[:status] if params.key?(:status)

          # A recurrence that is present stays in the body, nil included: it is sent as JSON null, as
          # in 1.7.x, which the API treats like an absent recurrence. Only an absent keyword is not sent.
          body['recurrence'] = recurrence_wire(params[:recurrence]) if params.key?(:recurrence)

          body['attendees'] = Array(params[:attendees]).map { |a| attendee_email(a) } if params.key?(:attendees)

          body['conference'] = params[:conference] if params.key?(:conference)
          body['conferenceData'] = params[:conference_data] if params.key?(:conference_data)
          body['custom'] = params[:custom] if params.key?(:custom)
          body
        end

        # A RecurrenceRule or EventRecurrence goes through its to_wire; a Hash has its snake_case keys
        # mapped to the wire names (the wire name wins when both are given, other keys pass through);
        # anything else, nil included, is sent as given. The caller's Hash is not modified.
        def recurrence_wire(recurrence)
          case recurrence
          when RecurrenceRule, EventRecurrence then recurrence.to_wire
          when Hash then map_recurrence_keys(recurrence)
          else recurrence
          end
        end

        def map_recurrence_keys(rule)
          given = rule.keys.map(&:to_s)
          rule.each_with_object({}) do |(key, value), out|
            name = key.to_s
            wire = RECURRENCE_WIRE_KEYS[name]
            if wire.nil? then out[name] = value
            elsif !given.include?(wire) then out[wire] = value
            end
          end
        end

        # The API takes attendees as email strings; an Attendee or a Hash is reduced to its email.
        def attendee_email(attendee)
          case attendee
          when Attendee then attendee.email
          when Hash then attendee['email'] || attendee[:email]
          else attendee
          end
        end
      end
    end
  end
end

# frozen_string_literal: true

module Mobiscroll
  module Connect
    # The rule of a recurring series as the API returns it, on series masters (`recurrence` of a
    # CalendarEvent). Occurrences have none (nil); their `recurring_event_id` names the series.
    # Available from version 1.8.0.
    #
    # It can be sent back as the `recurrence` of Events#update: the same rule leaves the series and
    # its exceptions untouched, and `exceptions` and `lossy` are ignored on write (see #to_wire).
    #
    # `frequency` is nil for a rule repeating more often than daily (made outside Connect); `lossy`
    # is then true.
    #
    # `exceptions`: the original start of every deleted or changed occurrence of the whole series,
    # as the Strings the API sends (`YYYYMMDDTHHMMSSZ` in UTC, UTC midnight for an all-day series),
    # ascending, not parsed; [] when there are none.
    #
    # `lossy`: true when the provider's rule has a part no field describes (the full rule is in the
    # event's `original`), or when `exceptions` may be incomplete because the series could not be
    # read. Updating with a recurrence whose `lossy` is true is rejected with a ValidationError.
    EventRecurrence = Struct.new(
      :frequency, :interval, :count, :until, :by_day, :by_month_day, :by_month, :by_set_pos,
      :week_start, :exceptions, :lossy,
      keyword_init: true
    ) do
      # Builds the rule from the API's Hash (String or Symbol keys); unknown fields are ignored.
      def self.from_h(hash)
        return nil if hash.nil?

        fetch = ->(key) { hash.key?(key) ? hash[key] : hash[key.to_sym] }
        list = ->(key) { fetch.call(key).then { |value| value.is_a?(Array) ? value.dup : nil } }
        exceptions = list.call('exceptions')

        new(
          frequency: fetch.call('frequency'),
          interval: fetch.call('interval'),
          count: fetch.call('count'),
          until: fetch.call('until'),
          by_day: list.call('byDay'),
          by_month_day: list.call('byMonthDay'),
          by_month: list.call('byMonth'),
          by_set_pos: list.call('bySetPos'),
          week_start: fetch.call('weekStart'),
          exceptions: exceptions ? exceptions.map(&:to_s) : [],
          lossy: fetch.call('lossy') == true
        )
      end

      # The rule in the API's wire format (camelCase String keys); fields that are nil are left out,
      # `exceptions` and `lossy` are always included.
      def to_wire
        wire = {}
        wire['frequency'] = frequency unless frequency.nil?
        wire['interval'] = interval unless interval.nil?
        wire['count'] = count unless count.nil?
        wire['until'] = self[:until] unless self[:until].nil?
        wire['byDay'] = by_day unless by_day.nil?
        wire['byMonthDay'] = by_month_day unless by_month_day.nil?
        wire['byMonth'] = by_month unless by_month.nil?
        wire['bySetPos'] = by_set_pos unless by_set_pos.nil?
        wire['weekStart'] = week_start unless week_start.nil?
        wire['exceptions'] = Array(exceptions).dup
        wire['lossy'] = lossy == true
        wire
      end
    end
  end
end

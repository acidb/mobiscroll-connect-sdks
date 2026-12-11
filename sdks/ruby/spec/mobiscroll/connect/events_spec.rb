# frozen_string_literal: true

require 'spec_helper'
require 'support/mock_server'
require 'json'

RSpec.describe Mobiscroll::Connect::Resources::Events do
  let(:client) { MockServer.client_with_tokens }

  let(:event_fixture) do
    {
      'provider' => 'google',
      'id' => 'evt-1',
      'calendarId' => 'primary',
      'title' => 'Team Meeting',
      'start' => '2024-01-15T10:00:00Z',
      'end' => '2024-01-15T11:00:00Z',
      'allDay' => false
    }
  end

  describe '#list' do
    it 'returns an EventsListResponse' do
      MockServer.stub_json(:get, '/events', {
                             'events' => [event_fixture],
                             'pageSize' => 50,
                             'nextPageToken' => nil
                           })

      result = client.events.list
      expect(result).to be_a(Mobiscroll::Connect::EventsListResponse)
      expect(result.events.length).to eq(1)
      expect(result.events.first.title).to eq('Team Meeting')
      expect(result.events.first.end_time).to eq('2024-01-15T11:00:00Z')
    end

    it 'ignores fields this SDK version does not know' do
      MockServer.stub_json(:get, '/events', {
                             'events' => [event_fixture.merge('provider' => 'zoho', 'futureField' => 'x')],
                             'pageSize' => 50,
                             'futureListField' => 5
                           })

      result = client.events.list
      expect(result.events.first.provider).to eq('zoho')
      expect(result.events.first.title).to eq('Team Meeting')
    end

    it 'encodes calendar_ids as a JSON query param' do
      stub = WebMock.stub_request(:get, "#{MockServer::BASE_URL}/events")
                    .with(query: hash_including('calendarIds' => '{"google":["primary"]}'))
                    .to_return(
                      status: 200,
                      body: JSON.generate({ 'events' => [], 'pageSize' => 50 }),
                      headers: { 'Content-Type' => 'application/json' }
                    )

      client.events.list(calendar_ids: { 'google' => ['primary'] })

      expect(stub).to have_been_requested
    end

    it 'supports pagination params' do
      stub = WebMock.stub_request(:get, /\A#{Regexp.escape("#{MockServer::BASE_URL}/events")}/)
                    .with(query: hash_including('pageSize' => '10', 'nextPageToken' => 'page1'))
                    .to_return(
                      status: 200,
                      body: JSON.generate({ 'events' => [], 'nextPageToken' => 'page2' }),
                      headers: { 'Content-Type' => 'application/json' }
                    )

      result = client.events.list(page_size: 10, next_page_token: 'page1')
      expect(stub).to have_been_requested
      _ = result
    end

    describe 'event_ids, include_cancelled and info' do
      let(:empty_page) { { 'events' => [] } }

      def stub_events
        WebMock.stub_request(:get, /\A#{Regexp.escape("#{MockServer::BASE_URL}/events")}/)
               .to_return(
                 status: 200,
                 body: JSON.generate(empty_page),
                 headers: { 'Content-Type' => 'application/json' }
               )
      end

      def query_of(request)
        URI.decode_www_form(request.uri.query).to_h
      end

      it 'sends event_ids JSON-encoded as the eventIds query param' do
        stub_events
        event_ids = {
          'google' => { 'ana@example.com' => %w[abc123 def456] },
          'microsoft' => { 'AAMk' => ['x1'] }
        }

        client.events.list(event_ids: event_ids)

        expect(WebMock).to(have_requested(:get, /events/).with do |req|
          query = query_of(req)
          query.keys == ['eventIds'] && JSON.parse(query['eventIds']) == event_ids
        end)
      end

      it 'sends event_ids together with single_events: false' do
        stub_events

        client.events.list(event_ids: { 'google' => { 'ana@example.com' => ['abc123'] } }, single_events: false)

        expect(WebMock).to(have_requested(:get, /events/).with do |req|
          query = query_of(req)
          query['singleEvents'] == 'false' &&
            JSON.parse(query['eventIds']) == { 'google' => { 'ana@example.com' => ['abc123'] } } &&
            !query.key?('calendarIds')
        end)
      end

      it 'sends an empty event_ids as {} instead of dropping it' do
        stub_events

        client.events.list(event_ids: {})

        expect(WebMock).to(have_requested(:get, /events/).with { |req| query_of(req) == { 'eventIds' => '{}' } })
      end

      it 'sends include_cancelled: true and include_cancelled: false' do
        stub_events

        client.events.list(include_cancelled: true)
        client.events.list(include_cancelled: false)

        expect(WebMock).to have_requested(:get, "#{MockServer::BASE_URL}/events")
          .with(query: { 'includeCancelled' => 'true' }).once
        expect(WebMock).to have_requested(:get, "#{MockServer::BASE_URL}/events")
          .with(query: { 'includeCancelled' => 'false' }).once
      end

      it 'does not send include_cancelled or event_ids when they are nil' do
        stub_events

        client.events.list(single_events: true, include_cancelled: nil, event_ids: nil)

        expect(WebMock).to have_requested(:get, "#{MockServer::BASE_URL}/events")
          .with(query: { 'singleEvents' => 'true' })
      end

      it 'returns info from the response' do
        MockServer.stub_json(:get, '/events', {
                               'events' => [],
                               'info' => { 'google' => 'No connected account can read calendar ana@example.com' }
                             })

        result = client.events.list(event_ids: { 'google' => { 'ana@example.com' => ['abc123'] } })

        expect(result.info).to eq({ 'google' => 'No connected account can read calendar ana@example.com' })
      end

      it 'reads info as nil when the response has none' do
        MockServer.stub_json(:get, '/events', { 'events' => [] })

        expect(client.events.list.info).to be_nil
      end
    end
  end

  describe '#create' do
    it 'creates an event and returns a CalendarEvent' do
      MockServer.stub_json(:post, '/event', event_fixture)

      event = client.events.create(
        provider: 'google',
        calendar_id: 'primary',
        title: 'Team Meeting',
        start: '2024-01-15T10:00:00Z',
        end: '2024-01-15T11:00:00Z'
      )

      expect(event).to be_a(Mobiscroll::Connect::CalendarEvent)
      expect(event.id).to eq('evt-1')
      expect(event.title).to eq('Team Meeting')
    end

    it 'serializes recurrence rule to wire format' do
      stub = WebMock.stub_request(:post, "#{MockServer::BASE_URL}/event")
                    .with { |req| JSON.parse(req.body).dig('recurrence', 'frequency') == 'WEEKLY' }
                    .to_return(
                      status: 200,
                      body: JSON.generate(event_fixture),
                      headers: { 'Content-Type' => 'application/json' }
                    )

      rule = Mobiscroll::Connect::RecurrenceRule.new(
        frequency: 'WEEKLY',
        interval: 1,
        by_day: %w[MO WE]
      )

      client.events.create(
        provider: 'google',
        calendar_id: 'primary',
        title: 'Recurring Meeting',
        start: '2024-01-15T10:00:00Z',
        end: '2024-01-15T11:00:00Z',
        recurrence: rule
      )

      expect(stub).to have_been_requested
    end

    it 'sends attendees as email strings and the writable fields the API accepts' do
      sent = nil
      WebMock.stub_request(:post, "#{MockServer::BASE_URL}/event")
             .with { |req| sent = JSON.parse(req.body) }
             .to_return(status: 201, body: JSON.generate(event_fixture),
                        headers: { 'Content-Type' => 'application/json' })

      client.events.create(
        provider: 'google',
        calendar_id: 'primary',
        title: 'Team Meeting',
        start: '2024-01-15T10:00:00Z',
        end: '2024-01-15T11:00:00Z',
        attendees: [
          Mobiscroll::Connect::Attendee.new(email: 'ana@company.com', status: 'accepted'),
          { 'email' => 'bob@company.com' },
          'zoe@example.com'
        ],
        status: 'tentative',
        conference: 'https://meet.example.com/x',
        conference_data: { 'autoGenerate' => true },
        color: '#ff0000'
      )

      expect(sent['attendees']).to eq(%w[ana@company.com bob@company.com zoe@example.com])
      expect(sent['status']).to eq('tentative')
      expect(sent['conference']).to eq('https://meet.example.com/x')
      expect(sent['conferenceData']).to eq({ 'autoGenerate' => true })
      expect(sent).not_to have_key('color')
    end
  end

  describe 'recurrence' do
    let(:master) do
      {
        'provider' => 'microsoft', 'id' => 'series1', 'calendarId' => 'cal1', 'title' => 'Standup',
        'start' => '2027-03-16T08:00:00Z', 'end' => '2027-03-16T08:15:00Z', 'allDay' => false,
        'recurrence' => {
          'frequency' => 'MONTHLY', 'interval' => 1, 'byDay' => ['TU'], 'bySetPos' => [-1],
          'weekStart' => 'MO', 'exceptions' => ['20270427T080000Z'], 'lossy' => false
        }
      }
    end
    let(:base) do
      { provider: 'google', calendar_id: 'cal1', title: 'Review',
        start: '2027-03-09T10:00:00Z', end: '2027-03-09T11:00:00Z' }
    end
    let(:update_base) { { provider: 'microsoft', calendar_id: 'cal1', event_id: 'series1' } }
    let(:weekdays) { %w[MO TU WE TH FR] }
    let(:last_weekday) { { 'frequency' => 'MONTHLY', 'byDay' => weekdays, 'bySetPos' => [-1] } }

    def stub_write(method, status = 200, body = master)
      sent = []
      WebMock.stub_request(method, "#{MockServer::BASE_URL}/event")
             .with { |req| sent << req.body }
             .to_return(status: status, body: JSON.generate(body), headers: { 'Content-Type' => 'application/json' })
      sent
    end

    it 'sends week_start, by_set_pos and an ordinal by_day from a Hash with the API names' do
      sent = stub_write(:post, 201)

      client.events.create(**base, recurrence: { 'frequency' => 'MONTHLY', 'byDay' => ['2TU'],
                                                 'weekStart' => 'SU', 'count' => 6 })

      expect(JSON.parse(sent.last)['recurrence'])
        .to eq({ 'frequency' => 'MONTHLY', 'byDay' => ['2TU'], 'weekStart' => 'SU', 'count' => 6 })
    end

    it 'maps the snake_case keys of a recurrence Hash, with Symbol or String keys' do
      sent = stub_write(:post, 201)

      client.events.create(**base, recurrence: { frequency: 'MONTHLY', by_day: weekdays, by_set_pos: [-1] })
      expect(JSON.parse(sent.last)['recurrence']).to eq(last_weekday)

      rule = { 'frequency' => 'YEARLY', 'by_month' => [3], 'by_month_day' => [9], 'week_start' => 'SU',
               'by_day' => ['-1FR'], 'custom' => 1 }
      client.events.create(**base, recurrence: rule)
      expect(JSON.parse(sent.last)['recurrence']).to eq(
        { 'frequency' => 'YEARLY', 'byMonth' => [3], 'byMonthDay' => [9], 'weekStart' => 'SU',
          'byDay' => ['-1FR'], 'custom' => 1 }
      )
    end

    it 'keeps the API name when a Hash has both forms of a field, and does not modify the Hash' do
      sent = stub_write(:post, 201)
      rule = { frequency: 'WEEKLY', by_day: ['MO'], 'byDay' => ['TU'] }
      copy = rule.dup

      client.events.create(**base, recurrence: rule)

      expect(JSON.parse(sent.last)['recurrence']).to eq({ 'frequency' => 'WEEKLY', 'byDay' => ['TU'] })
      expect(rule).to eq(copy)
      expect(rule.keys).to eq(copy.keys)
    end

    it 'sends week_start and by_set_pos of a RecurrenceRule' do
      sent = stub_write(:post, 201)
      rule = Mobiscroll::Connect::RecurrenceRule.new(frequency: 'MONTHLY', by_day: weekdays,
                                                     by_set_pos: [-1], week_start: 'SU')

      client.events.create(**base, recurrence: rule)

      expect(JSON.parse(sent.last)['recurrence'])
        .to eq(last_weekday.merge('weekStart' => 'SU'))
    end

    it 'returns the recurrence of a series master with exceptions and lossy, and nil on an occurrence' do
      occurrence = event_fixture.merge('id' => 'occ1', 'recurringEventId' => 'series1')
      MockServer.stub_json(:get, '/events', { 'events' => [master, occurrence], 'pageSize' => 50 })

      series, occ = client.events.list(single_events: false).events

      expect(series.recurrence).to be_a(Mobiscroll::Connect::EventRecurrence)
      expect(series.recurrence).to have_attributes(
        frequency: 'MONTHLY', interval: 1, by_day: ['TU'], by_set_pos: [-1], week_start: 'MO',
        exceptions: ['20270427T080000Z'], lossy: false, count: nil, until: nil
      )
      expect(occ.recurrence).to be_nil
      expect(occ.recurring_event_id).to eq('series1')
    end

    it 'reads a recurrence without frequency or exceptions, and one with Symbol keys' do
      sub_daily = Mobiscroll::Connect::EventRecurrence.from_h({ 'lossy' => true })
      expect(sub_daily).to have_attributes(frequency: nil, exceptions: [], lossy: true)

      symbols = Mobiscroll::Connect::EventRecurrence.from_h({ frequency: 'DAILY', byDay: ['MO'], future: 1 })
      expect(symbols).to have_attributes(frequency: 'DAILY', by_day: ['MO'], exceptions: [], lossy: false)
      expect(Mobiscroll::Connect::EventRecurrence.from_h(nil)).to be_nil
    end

    it 'sends recurrence: nil as JSON null on update' do
      sent = stub_write(:put, 200, master.except('recurrence'))

      updated = client.events.update(**update_base, recurrence: nil)

      expect(sent.last.delete(' ')).to include('"recurrence":null')
      expect(JSON.parse(sent.last)).to have_key('recurrence')
      expect(updated.recurrence).to be_nil
    end

    it 'sends nil fields as JSON null on update and leaves omitted keywords out' do
      sent = stub_write(:put)

      client.events.update(
        **update_base,
        title: nil, description: nil, location: nil, attendees: nil, custom: nil,
        availability: nil, privacy: nil, status: nil, conference: nil
      )

      body = JSON.parse(sent.last)
      %w[title description location custom availability privacy status conference].each do |key|
        expect(body).to have_key(key)
        expect(body[key]).to be_nil
      end
      expect(body['attendees']).to eq([])
      expect(body).not_to have_key('start')
      expect(body).not_to have_key('recurrence')
    end

    it 'does not send recurrence on update when the keyword is absent' do
      sent = stub_write(:put)

      client.events.update(**update_base, title: 'New title')

      expect(JSON.parse(sent.last)).not_to have_key('recurrence')
    end

    it 'sends a returned recurrence back on update' do
      sent = stub_write(:put)
      listed = Mobiscroll::Connect::EventRecurrence.from_h(master['recurrence'])

      client.events.update(**update_base, recurrence: listed)

      expect(JSON.parse(sent.last)['recurrence']).to eq(master['recurrence'])
    end

    it 'leaves out the nil fields of EventRecurrence#to_wire but always sends exceptions and lossy' do
      rule = Mobiscroll::Connect::EventRecurrence.new(frequency: 'DAILY', count: 3)

      expect(rule.to_wire).to eq({ 'frequency' => 'DAILY', 'count' => 3, 'exceptions' => [], 'lossy' => false })
    end

    it 'returns the new series for update_mode: following' do
      sent = stub_write(:put, 200, master.merge('id' => 'series2', 'title' => 'Standup (new)'))

      result = client.events.update(
        provider: 'microsoft', calendar_id: 'cal1', event_id: 'occurrence3',
        recurring_event_id: 'series1', update_mode: 'following', title: 'Standup (new)'
      )

      expect(result.id).to eq('series2')
      expect(result.recurrence.frequency).to eq('MONTHLY')
      expect(JSON.parse(sent.last)).to include('updateMode' => 'following', 'recurringEventId' => 'series1')
    end

    it 'exposes the API error code of a rejected rule as ValidationError#reason' do
      body = { 'message' => 'count and until cannot both be set', 'code' => 'recurrence_invalid' }
      MockServer.stub_json(:post, '/event', body, status: 400)

      expect do
        client.events.create(**base, recurrence: { frequency: 'DAILY', count: 3, until: '20271231T235959Z' })
      end.to raise_error(Mobiscroll::Connect::ValidationError) { |e|
        expect(e.reason).to eq('recurrence_invalid')
        expect(e.code).to eq('VALIDATION_ERROR')
        expect(e.message).to eq('count and until cannot both be set')
      }
    end
  end

  describe 'wire-spelled fields' do
    it 'sends conferenceData, allDay, recurringEventId and updateMode passed in camelCase' do
      sent = nil
      WebMock.stub_request(:put, "#{MockServer::BASE_URL}/event")
             .with { |req| sent = JSON.parse(req.body) }
             .to_return(status: 200, body: JSON.generate(event_fixture),
                        headers: { 'Content-Type' => 'application/json' })

      client.events.update(
        provider: 'google', calendar_id: 'primary', event_id: 'e1',
        conferenceData: { 'autoGenerate' => true }, allDay: true, recurringEventId: 'r1', updateMode: 'all'
      )

      expect(sent).to include('conferenceData' => { 'autoGenerate' => true }, 'allDay' => true,
                              'recurringEventId' => 'r1', 'updateMode' => 'all')
    end
  end

  describe '#update' do
    it 'updates an event and returns the updated CalendarEvent' do
      updated = event_fixture.merge('title' => 'Updated Meeting')
      MockServer.stub_json(:put, '/event', updated)

      event = client.events.update(
        provider: 'google',
        calendar_id: 'primary',
        event_id: 'evt-1',
        title: 'Updated Meeting'
      )

      expect(event.title).to eq('Updated Meeting')
    end
  end

  describe '#delete' do
    it 'deletes an event and returns nil' do
      MockServer.stub_status(:delete, '/event', 204)

      result = client.events.delete(
        provider: 'google',
        calendar_id: 'primary',
        event_id: 'evt-1'
      )

      expect(result).to be_nil
    end

    it 'sends delete_mode and recurring_event_id' do
      stub = WebMock.stub_request(:delete, "#{MockServer::BASE_URL}/event")
                    .with(query: hash_including('deleteMode' => 'all', 'recurringEventId' => 'evt-series'))
                    .to_return(status: 204, body: '')

      client.events.delete(
        provider: 'google',
        calendar_id: 'primary',
        event_id: 'evt-instance',
        recurring_event_id: 'evt-series',
        delete_mode: 'all'
      )

      expect(stub).to have_been_requested
    end
  end
end

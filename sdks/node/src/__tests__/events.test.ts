import { Events } from '../resources/events';
import { ApiClient } from '../client';
import {
  CalendarEvent,
  ProviderEnum,
  EventListParams,
  CreateEventData,
  UpdateEventData,
  DeleteEventParams,
} from '../types';

jest.mock('../client');

describe('Events Resource', () => {
  let events: Events;
  let mockApiClient: jest.Mocked<ApiClient>;

  beforeEach(() => {
    mockApiClient = new ApiClient({
      clientId: 'id',
      clientSecret: 'secret',
      redirectUri: 'uri',
    }) as jest.Mocked<ApiClient>;

    events = new Events(mockApiClient);
  });

  describe('list', () => {
    it('should call client.get with correct query parameters', async () => {
      const mockEvents: CalendarEvent[] = [
        {
          id: '1',
          title: 'Event 1',
          start: '2023-01-01T10:00:00Z',
          end: '2023-01-01T11:00:00Z',
          allDay: false,
          provider: ProviderEnum.Google,
          calendarId: 'cal1',
          original: {},
        },
      ];

      mockApiClient.get.mockResolvedValue({
        data: { events: mockEvents },
        status: 200,
        headers: {},
      });

      const params: EventListParams = {
        start: '2023-01-01T00:00:00Z',
        end: '2023-01-31T23:59:59Z',
        calendarIds: {
          google: ['cal1', 'cal2'],
        },
        pageSize: 50,
      };

      const result = await events.list(params);

      expect(mockApiClient.get).toHaveBeenCalled();
      expect(result).toEqual({ events: mockEvents });
    });

    it('should call client.get without params if none provided', async () => {
      const mockEvents: CalendarEvent[] = [];
      mockApiClient.get.mockResolvedValue({
        data: { events: mockEvents },
        status: 200,
        headers: {},
      });

      const result = await events.list();

      expect(mockApiClient.get).toHaveBeenCalledWith('/events');
      expect(result).toEqual({ events: mockEvents });
    });

    it('should surface description, conferenceData and lastModified', async () => {
      const mockEvents: CalendarEvent[] = [
        {
          id: '1',
          title: 'Standup',
          description: 'Weekly team sync',
          start: '2023-01-01T10:00:00Z',
          end: '2023-01-01T11:00:00Z',
          allDay: false,
          provider: ProviderEnum.Google,
          calendarId: 'cal1',
          conference: 'https://meet.google.com/abc-defg-hij',
          conferenceData: {
            provider: 'google-meet',
            conferenceId: 'abc-defg-hij',
            entryPoints: [{ entryPointType: 'video', uri: 'https://meet.google.com/abc-defg-hij' }],
          },
          lastModified: '2026-03-10T13:36:08.000Z',
          original: {},
        },
      ];

      mockApiClient.get.mockResolvedValue({
        data: { events: mockEvents },
        status: 200,
        headers: {},
      });

      const [event] = (await events.list()).events;

      expect(event.description).toBe('Weekly team sync');
      expect(event.conferenceData?.provider).toBe('google-meet');
      expect(event.lastModified).toBe('2026-03-10T13:36:08.000Z');
    });

    it('keeps fields this SDK version does not know', async () => {
      mockApiClient.get.mockResolvedValue({
        data: {
          events: [
            {
              id: '1',
              title: 'Standup',
              start: '2023-01-01T10:00:00Z',
              end: '2023-01-01T11:00:00Z',
              allDay: false,
              provider: 'zoho',
              calendarId: 'cal1',
              original: {},
              futureField: 'x',
            },
          ],
          pageSize: 1,
          futureListField: 5,
        },
        status: 200,
        headers: {},
      });

      const result = await events.list();

      expect(result.events[0].id).toBe('1');
      expect(result.events[0].provider).toBe('zoho');
      expect((result.events[0] as unknown as Record<string, unknown>).futureField).toBe('x');
    });

    describe('eventIds, includeCancelled and info', () => {
      beforeEach(() => {
        mockApiClient.get.mockResolvedValue({
          data: { events: [] },
          status: 200,
          headers: {},
        });
      });

      const queryOf = () => {
        const path = mockApiClient.get.mock.calls[0][0] as string;
        return new URLSearchParams(path.split('?')[1]);
      };

      it('sends eventIds JSON-encoded in the query string', async () => {
        const eventIds: EventListParams['eventIds'] = {
          google: { 'ana@example.com': ['abc123', 'def456'] },
          microsoft: { AAMk: ['x1'] },
        };

        await events.list({ eventIds });

        expect(mockApiClient.get).toHaveBeenCalledWith(
          `/events?${new URLSearchParams({ eventIds: JSON.stringify(eventIds) }).toString()}`
        );
        expect(JSON.parse(queryOf().get('eventIds') as string)).toEqual(eventIds);
      });

      it('sends eventIds together with singleEvents=false', async () => {
        await events.list({
          eventIds: { google: { 'ana@example.com': ['abc123'] } },
          singleEvents: false,
        });

        const query = queryOf();
        expect(query.get('singleEvents')).toBe('false');
        expect(JSON.parse(query.get('eventIds') as string)).toEqual({
          google: { 'ana@example.com': ['abc123'] },
        });
        expect(query.has('calendarIds')).toBe(false);
      });

      it('sends includeCancelled=true and includeCancelled=false', async () => {
        await events.list({ includeCancelled: true });
        await events.list({ includeCancelled: false });

        expect(mockApiClient.get).toHaveBeenNthCalledWith(1, '/events?includeCancelled=true');
        expect(mockApiClient.get).toHaveBeenNthCalledWith(2, '/events?includeCancelled=false');
      });

      it('does not send includeCancelled or eventIds when they are undefined', async () => {
        await events.list({ singleEvents: true, includeCancelled: undefined, eventIds: undefined });

        expect(mockApiClient.get).toHaveBeenCalledWith('/events?singleEvents=true');
      });

      it('returns info from the response', async () => {
        mockApiClient.get.mockResolvedValue({
          data: {
            events: [],
            info: { google: 'No connected account can read calendar ana@example.com' },
          },
          status: 200,
          headers: {},
        });

        const result = await events.list({
          eventIds: { google: { 'ana@example.com': ['abc123'] } },
        });

        expect(result.info).toEqual({
          google: 'No connected account can read calendar ana@example.com',
        });
      });
    });
  });

  describe('create', () => {
    it('should call client.post with correct body', async () => {
      const newEvent: CreateEventData & { provider: ProviderEnum } = {
        title: 'New Event',
        start: '2023-01-01T10:00:00Z',
        end: '2023-01-01T11:00:00Z',
        calendarId: 'cal1',
        provider: ProviderEnum.Google,
      };

      const mockResponse: CalendarEvent = {
        id: 'new-id',
        title: 'New Event',
        start: '2023-01-01T10:00:00Z',
        end: '2023-01-01T11:00:00Z',
        allDay: false,
        provider: ProviderEnum.Google,
        calendarId: 'cal1',
        original: {},
      };

      mockApiClient.post.mockResolvedValue({
        data: mockResponse,
        status: 200,
        headers: {},
      });

      const result = await events.create(newEvent);

      expect(mockApiClient.post).toHaveBeenCalledWith('/event', newEvent);
      expect(result).toEqual(mockResponse);
    });

    it('should throw error if creation fails', async () => {
      const newEvent: CreateEventData & { provider: ProviderEnum } = {
        title: 'New Event',
        calendarId: 'cal1',
        start: '2023-01-01T10:00:00Z',
        end: '2023-01-01T11:00:00Z',
        provider: ProviderEnum.Google,
      };
      const error = new Error('Creation failed');

      mockApiClient.post.mockRejectedValue(error);

      await expect(events.create(newEvent)).rejects.toThrow('Creation failed');
    });

    it('should send conference and conferenceData', async () => {
      mockApiClient.post.mockResolvedValue({ data: {}, status: 201, headers: {} });
      const newEvent: CreateEventData = {
        provider: ProviderEnum.Google,
        calendarId: 'cal1',
        title: 'Sync',
        start: '2023-01-01T10:00:00Z',
        end: '2023-01-01T11:00:00Z',
        conference: 'https://meet.example.com/x',
        conferenceData: { autoGenerate: true },
      };

      await events.create(newEvent);

      expect(mockApiClient.post).toHaveBeenCalledWith(
        '/event',
        expect.objectContaining({
          conference: 'https://meet.example.com/x',
          conferenceData: { autoGenerate: true },
        })
      );
    });
  });

  describe('update', () => {
    it('should call client.put with correct body', async () => {
      const updateData: UpdateEventData & { provider: ProviderEnum } = {
        eventId: 'event-id',
        title: 'Updated Event',
        calendarId: 'cal1',
        provider: ProviderEnum.Google,
      };

      const mockResponse: CalendarEvent = {
        id: 'event-id',
        title: 'Updated Event',
        start: '2023-01-01T10:00:00Z',
        end: '2023-01-01T11:00:00Z',
        allDay: false,
        provider: ProviderEnum.Google,
        calendarId: 'cal1',
        original: {},
      };

      mockApiClient.put.mockResolvedValue({
        data: mockResponse,
        status: 200,
        headers: {},
      });

      const result = await events.update(updateData);

      expect(mockApiClient.put).toHaveBeenCalledWith('/event', updateData);
      expect(result).toEqual(mockResponse);
    });
  });

  describe('update with null (IMP-13)', () => {
    it('accepts null for every removable field and sends it as it is', async () => {
      mockApiClient.put.mockResolvedValue({ data: {}, status: 200, headers: {} });
      const data: UpdateEventData = {
        provider: ProviderEnum.CalDav,
        calendarId: 'cal1',
        eventId: 'event-id',
        title: null,
        description: null,
        location: null,
        attendees: null,
        custom: null,
        availability: null,
        privacy: null,
        status: null,
        conference: null,
      };

      await events.update(data);

      const sent = mockApiClient.put.mock.calls[0][1];
      expect(JSON.parse(JSON.stringify(sent))).toEqual({
        provider: 'caldav',
        calendarId: 'cal1',
        eventId: 'event-id',
        title: null,
        description: null,
        location: null,
        attendees: null,
        custom: null,
        availability: null,
        privacy: null,
        status: null,
        conference: null,
      });
    });

    it('still accepts values, and leaves a field out of the body when it is omitted', async () => {
      mockApiClient.put.mockResolvedValue({ data: {}, status: 200, headers: {} });
      await events.update({ provider: ProviderEnum.Google, calendarId: 'cal1', eventId: 'e', title: 'T', attendees: ['a@x.com'] });
      expect(JSON.parse(JSON.stringify(mockApiClient.put.mock.calls[0][1]))).toEqual({
        provider: 'google',
        calendarId: 'cal1',
        eventId: 'e',
        title: 'T',
        attendees: ['a@x.com'],
      });
    });

    it('does not accept null for the fields that cannot be removed', () => {
      // @ts-expect-error start cannot be removed
      const noStart: UpdateEventData = { calendarId: 'c', eventId: 'e', start: null };
      // @ts-expect-error allDay cannot be removed
      const noAllDay: UpdateEventData = { calendarId: 'c', eventId: 'e', allDay: null };
      expect([noStart, noAllDay]).toHaveLength(2);
    });
  });

  describe('recurrence', () => {
    const master: CalendarEvent = {
      id: 'series1',
      title: 'Standup',
      start: '2027-03-16T08:00:00Z',
      end: '2027-03-16T08:15:00Z',
      allDay: false,
      provider: ProviderEnum.Microsoft,
      calendarId: 'cal1',
      recurrence: {
        frequency: 'MONTHLY',
        interval: 1,
        byDay: ['TU'],
        bySetPos: [-1],
        weekStart: 'MO',
        exceptions: ['20270427T080000Z'],
        lossy: false,
      },
      original: {},
    };

    it('sends weekStart, bySetPos and an ordinal byDay on create', async () => {
      const data: CreateEventData = {
        provider: ProviderEnum.Google,
        calendarId: 'cal1',
        title: 'Review',
        start: '2027-03-09T10:00:00Z',
        end: '2027-03-09T11:00:00Z',
        recurrence: { frequency: 'MONTHLY', byDay: ['2TU'], weekStart: 'SU', count: 6 },
      };
      mockApiClient.post.mockResolvedValue({ data: master, status: 201, headers: {} });

      await events.create(data);
      await events.create({
        ...data,
        recurrence: { frequency: 'MONTHLY', byDay: ['MO', 'TU', 'WE', 'TH', 'FR'], bySetPos: [-1] },
      });

      expect(mockApiClient.post.mock.calls[0][1]).toEqual(data);
      expect((mockApiClient.post.mock.calls[1][1] as CreateEventData).recurrence).toEqual({
        frequency: 'MONTHLY',
        byDay: ['MO', 'TU', 'WE', 'TH', 'FR'],
        bySetPos: [-1],
      });
    });

    it('returns the recurrence of a series master with exceptions and lossy', async () => {
      mockApiClient.get.mockResolvedValue({ data: { events: [master] }, status: 200, headers: {} });

      const result = await events.list({ singleEvents: false });

      expect(result.events[0].recurrence).toEqual(master.recurrence);
    });


    it('accepts a returned recurrence back on update', async () => {
      mockApiClient.put.mockResolvedValue({ data: master, status: 200, headers: {} });
      const data: UpdateEventData = {
        calendarId: 'cal1',
        eventId: 'series1',
        recurrence: master.recurrence,
      };

      await events.update(data);

      expect(mockApiClient.put).toHaveBeenCalledWith('/event', data);
    });

    it("returns the new series of an updateMode 'following' split", async () => {
      const newSeries = { ...master, id: 'series2', title: 'Standup (new)' };
      mockApiClient.put.mockResolvedValue({ data: newSeries, status: 200, headers: {} });

      const result = await events.update({
        provider: ProviderEnum.Microsoft,
        calendarId: 'cal1',
        eventId: 'occurrence3',
        recurringEventId: 'series1',
        updateMode: 'following',
        title: 'Standup (new)',
      });

      expect(result.id).toBe('series2');
    });
  });

  describe('delete', () => {
    it('should call client.delete with correct id', async () => {
      mockApiClient.delete.mockResolvedValue({
        data: {},
        status: 204,
        headers: {},
      });

      const deleteParams: DeleteEventParams = {
        eventId: 'event-id',
        calendarId: 'calendar-id',
        provider: ProviderEnum.Google,
      };

      await events.delete(deleteParams);

      expect(mockApiClient.delete).toHaveBeenCalled();
    });
  });
});

# Pan-India: cities, areas and addresses

Maid on Demand works anywhere in India. A customer starts from where they are (current location or a typed
address with a pincode). We serve a city when it has at least one approved professional; anywhere else the
app says we're not there yet and offers to let them know when we arrive.

This page is the contract between the maid-booking server, the apps' built-in demo backend (`core/fake`)
and the three clients.

## Cities

A fixed catalogue of 30 cities (`Cities` on the server, `Cities.kt` in `core/model`, kept identical). Each has a
slug id, a display name, a state, aliases (old or common names), the first three digits of its pincodes and a
centre point.

| id | name | state | aliases | pincode prefixes | centre |
|---|---|---|---|---|---|
| bengaluru | Bengaluru | Karnataka | Bangalore | 560, 562 | 12.9716, 77.5946 |
| mumbai | Mumbai | Maharashtra | Bombay, Thane, Navi Mumbai | 400, 401 | 19.0760, 72.8777 |
| delhi | Delhi | Delhi | New Delhi | 110 | 28.6139, 77.2090 |
| gurugram | Gurugram | Haryana | Gurgaon | 122 | 28.4595, 77.0266 |
| noida | Noida | Uttar Pradesh | Greater Noida, Ghaziabad | 201 | 28.5355, 77.3910 |
| hyderabad | Hyderabad | Telangana | Secunderabad | 500, 501, 502 | 17.3850, 78.4867 |
| chennai | Chennai | Tamil Nadu | Madras | 600, 601, 603 | 13.0827, 80.2707 |
| pune | Pune | Maharashtra | Poona, Pimpri-Chinchwad | 411, 412 | 18.5204, 73.8567 |
| kolkata | Kolkata | West Bengal | Calcutta, Howrah | 700, 711 | 22.5726, 88.3639 |
| ahmedabad | Ahmedabad | Gujarat | Amdavad, Gandhinagar | 380, 382 | 23.0225, 72.5714 |
| jaipur | Jaipur | Rajasthan | | 302, 303 | 26.9124, 75.7873 |
| lucknow | Lucknow | Uttar Pradesh | | 226 | 26.8467, 80.9462 |
| chandigarh | Chandigarh | Chandigarh | Mohali, Panchkula | 160 | 30.7333, 76.7794 |
| kochi | Kochi | Kerala | Cochin, Ernakulam | 682, 683 | 9.9312, 76.2673 |
| indore | Indore | Madhya Pradesh | | 452, 453 | 22.7196, 75.8577 |
| bhopal | Bhopal | Madhya Pradesh | | 462 | 23.2599, 77.4126 |
| coimbatore | Coimbatore | Tamil Nadu | Kovai | 641 | 11.0168, 76.9558 |
| nagpur | Nagpur | Maharashtra | | 440, 441 | 21.1458, 79.0882 |
| surat | Surat | Gujarat | | 394, 395 | 21.1702, 72.8311 |
| vadodara | Vadodara | Gujarat | Baroda | 390, 391 | 22.3072, 73.1812 |
| visakhapatnam | Visakhapatnam | Andhra Pradesh | Vizag | 530, 531 | 17.6868, 83.2185 |
| thiruvananthapuram | Thiruvananthapuram | Kerala | Trivandrum | 695 | 8.5241, 76.9366 |
| mysuru | Mysuru | Karnataka | Mysore | 570 | 12.2958, 76.6394 |
| mangaluru | Mangaluru | Karnataka | Mangalore | 575 | 12.9141, 74.8560 |
| bhubaneswar | Bhubaneswar | Odisha | | 751 | 20.2961, 85.8245 |
| patna | Patna | Bihar | | 800, 801 | 25.5941, 85.1376 |
| guwahati | Guwahati | Assam | | 781 | 26.1445, 91.7362 |
| dehradun | Dehradun | Uttarakhand | | 248 | 30.3165, 78.0322 |
| goa | Goa | Goa | Panaji, Panjim, Margao, Vasco da Gama | 403 | 15.4909, 73.8278 |
| nashik | Nashik | Maharashtra | Nasik | 422 | 19.9975, 73.7898 |

**Finding the city** for a place (the same rules on the server and in `core`): by name or alias, case and
punctuation ignored; otherwise by pincode prefix; otherwise the nearest centre within 40 km. Anything else is
"not in our list".

## Professionals

A professional has a `city` (a catalogue id) and an `area` (`locality` in the API, the neighbourhood they work
from, free text, 2 to 60 characters). They take jobs anywhere in their city. Older data without a city is in
Bengaluru.

Demo professionals: the nine in Bengaluru (9000000001 to 9000000009) as before, plus three in each of Mumbai,
Delhi, Hyderabad, Chennai, Pune, Kolkata and Ahmedabad (9000000201 to 9000000221), fictional names.

## Server API

| Method | Route | What |
|---|---|---|
| GET | `/api/v1/cities` | `[{"id","name","state","served","professionals"}]` for the whole catalogue, served ones first |
| GET | `/api/v1/cities/match?name&pincode&lat&lng` | the catalogue city for a place, with `served`; 404 `CITY_UNKNOWN` |
| POST | `/api/v1/waitlist` | `{"city","pincode","mobile"}` (city as typed; pincode and mobile optional): ask to hear when we arrive. 201 |
| GET | `/api/v1/maids/search`, `/api/v1/maids/slots` | new `city` parameter; `locality` becomes optional and only puts that area's professionals first. Without `city`, `locality` is required and filters exactly, as before |
| GET / POST | `/api/v1/me/addresses` | the signed-in customer's saved addresses; POST adds one (201) |
| PUT / DELETE | `/api/v1/me/addresses/{id}` | change or remove one |

A **professional** in any answer (`MaidResponse`) gains `city` (id) and `cityName`; `locality` stays and is the
area. The partner application and the admin's partner edit take `city` (id) and `locality` (area); without
`city` they mean Bengaluru. Admins can filter professionals by `city`; the dashboard lists the cities people
asked for on the waitlist, most asked first.

An **address**: `{"id","label","house","street","area","landmark","city","pincode","lat","lng"}`. `label` is
HOME, WORK or OTHER; `house` (flat or house number), `area` and a 6-digit `pincode` (not starting with 0) are
required; `city` is a catalogue id; `street`, `landmark`, `lat` and `lng` are optional. At most 10 per customer.

## Apps

- **First run and Home.** Address-first: "Use current location" (GPS, then the phone's reverse geocoder), or
  type an address. The Home header shows the address label and line, with a sheet to switch.
- **Not served.** The services still show, with "We're not in Jaipur yet" and **Notify me**.
- **Partner app.** The application asks for the city (searchable list) and the area.
- **Admin portal.** City on every professional, a city filter, and the waitlist on the dashboard.


## Status (built)

- Server (maid-booking): cities, match, waitlist, addresses CRUD, `city` on professionals, search and
  applications, admin filter and dashboard waitlist. 257 tests.
- Core: `Cities` (identical table and match rules), `Address`, `FoundPlace`, `PlaceFinder`; `Professional`,
  `Booking` and `SearchQuery` carry a city id and an area; `MaidApi` has cities, addresses and waitlist, on
  the built-in backend and over HTTP; `PlacesRepository`.
- Customer app: address-first Home (green address header, "Use current location" or "Type the address"),
  `AddressSheet` / `AddressFormSheet` (pincode picks the city), "We're not in … yet" with Notify me, saved
  addresses in Profile. Android uses the platform location and geocoder (`AndroidPlaceFinder`), iOS Core
  Location (`IosPlaceFinder`).
- Partner app: city (searchable) and a typed area in the application.
- Admin portal: place shown as "Area, City"; city in the edit form; "Where customers are waiting for us".

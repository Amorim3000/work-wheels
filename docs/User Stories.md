
**US1 (Carla)** As a fleet operations manager, I want to create a client organization and allocate a number of vehicles to it, so that the client can start using the service without manual setup.

**Acceptance Criteria**
-  Organization is created with a name and a number of vehicles
-  That many available vehicles are assigned to it
-  Request is rejected if more vehicles are requested than are available, showing how many are
-   A first admin account can be created for the organization


**US2 (Marta)** As a client manager, I want to create departments and assign employees to them with a role, so that the organization's structure is reflected in the platform.

**Acceptance Criteria**
-  Departments can be created and appear in the organization's list
-  Each employee has one role, and permissions depend on it
-  Moving an employee to another department updates the quota count immediately


**US3 (Marta)** As a client manager, I want to set a vehicle quota per department and booking rules, so that bikes are shared fairly and not hoarded.

**Acceptance Criteria**
-  A quota cannot exceed the vehicles allocated to the organization
-  A maximum booking duration can be set, and longer bookings are refused
-  Changes apply to new bookings only, existing bookings are not cancelled


**US4 (Marta)** As a client manager, I want to see each department's usage against its quota, so that I can reallocate bikes where they are needed.

**Acceptance Criteria**
-  Each department shows current usage next to its quota (e.g. 8/10)
-  Usage can be filtered by time period
-  Departments at 100% of their quota are highlighted


**US5 (Carla)** As a fleet operations manager, I want to register vehicles in the inventory with their type, so that the catalogue reflects what we can offer clients.

**Acceptance Criteria**
-  A vehicle can be registered with type, identifier and attributes
-  New vehicles start in the state "available"
-  A duplicate identifier is rejected
-  Type and attributes can be edited afterwards

**US6 (Carla)** As a fleet operations manager, I want a global overview of vehicles by lifecycle state and by client, so that I can spot shortages and idle vehicles.

**Acceptance Criteria**
-  Number of vehicles per state is displayed
-  Overview can be filtered by client and by vehicle type
-  Clients with no available vehicles are highlighted


**US7 (Carla)** As a fleet operations manager, I want to view a vehicle's telemetry, so that I know its real state without calling a technician.

**Acceptance Criteria**
-  Vehicle page shows battery, location, mileage, trip time and active fault codes
-  Time of the last data update is shown
-  Past trips and battery readings can be viewed for a chosen period


**US8 (Carla)** As a fleet operations manager, I want the system to automatically flag vehicles with low battery or fault codes, update their state and create a maintenance ticket, so that problems are caught and handled before users run into them.

**Acceptance Criteria**
-  Battery below the threshold flags the vehicle and hides it from booking
-  A fault code sets the vehicle to "out of service"
-  A ticket is created automatically with the fault code and location
-  The same fault on the same vehicle does not create a duplicate ticket


**US9 (João)** As an employee, I want to search for available vehicles by department and time slot, so that I can quickly find a bike for my trip.

**Acceptance Criteria**
-  Search accepts a department and a time slot
-  Only vehicles free for the whole slot are shown
-  Each result shows vehicle type and battery level
-  A "no vehicles available" message appears when nothing matches


**US10 (João)** As an employee, I want to book a vehicle, either now or for a future slot, and only be shown vehicles with enough battery, so that I don't arrive at a flat bike.

**Acceptance Criteria**
-  Booking can be made for now or for a future slot
-  Vehicles with too little battery for the trip are not bookable (Eu não sei bem se isto é calculável na vida real com diferentes modelos e o caralho, mas pelo uma estimativa dá para ter)
-  Booking is refused if the department quota is full or the slot overlaps another booking
-  A refusal shows the reason and suggests an alternative slot


**US11 (João)** As an employee, I want to modify or cancel my booking, so that I can adapt when my schedule changes.

**Acceptance Criteria**
-  A future booking can be cancelled, releasing the vehicle and updating the quota usage
-  The time slot can be changed only if the vehicle is still free and the quota allows it
-  A booking already in progress cannot be cancelled, and the user is told to end the trip instead


**US12 (João)** As an employee, I want to report a faulty vehicle in a few taps, so that it is taken out of circulation and repaired quickly.

**Acceptance Criteria**
-  A problem can be reported with a category and an optional note
-  A maintenance ticket is created
-  The vehicle is taken out of circulation and cannot be booked
-  Employees with a future booking on that vehicle are notified


**US13 (Carla)** As a fleet operations manager, I want to create a relocation ticket and assign it to a technician, so that capacity moves to where it is needed.

**Acceptance Criteria**
-  Ticket can be created with vehicles, a source and a destination
-  Ticket has the type "relocation"
-  Ticket can be assigned to a technician and appears in their list
-  Closing the ticket allocates the vehicles to the destination organization

**US14 (Rui)** As a field technician, I want to see my assigned tickets prioritised and grouped by location, with the fault code and battery state, so that I can plan my route and bring the right parts.

**Acceptance Criteria**
-  Only tickets assigned to me are shown
-  Tickets are ordered by priority
-  Tickets can be grouped by location
-  Opening a ticket shows fault code, battery state and location

**US15 (Rui)** As a field technician, I want to update a ticket's status (in progress, resolved), so that the vehicle returns to "available" without extra paperwork.

**Acceptance Criteria**
-  Status can be set to "in progress" and is saved with a timestamp
-  Setting "resolved" changes the vehicle's state to "available"
-  Updates made without signal are saved and synchronized when back online

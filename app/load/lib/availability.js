// What a correct answer of GET /api/v1/availability looks like (contract availability-search-rest-api.md).
// A fast answer that is not one of these is a failure, whatever its status.
const REASONS = ["NO_VEHICLE_AVAILABLE", "QUOTA_EXCEEDED"];

function body(response) {
  try {
    return response.json();
  } catch (error) {
    return null;
  }
}

const validVehicle = (vehicle, request) =>
  typeof vehicle.identifier === "string" &&
  vehicle.identifier !== "" &&
  vehicle.type === request.type &&
  (vehicle.batteryUnknown === true
    ? vehicle.batteryPercent === null
    : vehicle.batteryUnknown === false && vehicle.batteryPercent >= 0 && vehicle.batteryPercent <= 100);

/** A 200 that answers this request and does not contradict itself. */
export function validSearch(response, request) {
  if (response.status !== 200) return false;
  const result = body(response);
  if (!result || result.hubId !== request.hubId || result.type !== request.type) return false;
  if (Date.parse(result.end) - Date.parse(result.start) !== request.durationMinutes * 60000) return false;
  if (request.start !== "now" && Date.parse(result.start) !== Date.parse(request.start)) return false;
  if (!Array.isArray(result.vehicles) || !result.vehicles.every((v) => validVehicle(v, request))) return false;
  if (new Set(result.vehicles.map((v) => v.identifier)).size !== result.vehicles.length) return false;
  if (result.vehicles.length > 0) return result.reason === null && result.alternatives === null;
  const alternatives = result.alternatives;
  return (
    REASONS.includes(result.reason) &&
    alternatives !== null &&
    typeof alternatives === "object" &&
    Array.isArray(alternatives.otherHubs) &&
    alternatives.otherHubs.length <= (result.reason === "QUOTA_EXCEEDED" ? 0 : 3) &&
    alternatives.otherHubs.every((hub) => hub.vehicleCount > 0) &&
    (alternatives.nextFreeStart === null ||
      (Date.parse(alternatives.nextFreeStart.start) > Date.parse(result.start) &&
        alternatives.nextFreeStart.vehicleCount > 0))
  );
}

/** A refusal with the status and code the request deserves. */
export function validProblem(response, status, code) {
  const problem = body(response);
  return response.status === status && problem !== null && problem.code === code;
}

export const listed = (response) => {
  const result = body(response);
  return result && Array.isArray(result.vehicles) ? result.vehicles.map((v) => v.identifier) : null;
};

export const alternativesOf = (response) => (body(response) || {}).alternatives || null;

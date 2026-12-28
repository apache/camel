%dw 2.0
var unavailable = { status: 503, code: "UNAVAILABLE", message: "Try again later" }
var catalog = {
    "HTTP:NOT_FOUND": { status: 404, code: "NOT_FOUND", message: "Not found" },
    "HTTP:TIMEOUT": unavailable
}
var unexpected = { status: 500, code: "INTERNAL_ERROR", message: "Unexpected error" }

fun fromError(errorType: String, description: String | Null, id: String) = do {
    var entry = catalog[errorType] default unexpected
    ---
    {
        status: entry.status,
        body: {
            code: entry.code,
            message: entry.message,
            id: id,
            (details: [description]) if (entry.status < 500 and not isEmpty(description))
        }
    }
}

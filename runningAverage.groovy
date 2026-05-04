/**
 *  Running Average
 *
 *  A Hubitat app that maintains a running average from a comma-separated
 *  list stored in a Hub (string) Variable. When the input variable changes,
 *  the list is trimmed from the left to a maximum length, the average of
 *  its numeric values is computed, and the result is written to an output
 *  Hub Variable (decimal/number) at a configurable precision.
 *
 *  A simple Rule Machine peroidic interval rule can be used to generate
 *  the input list. Set the trigger to the desired interval, and use actions
 *  and conditions to append values to your list, e.g.:
 *    Set inputVar to %inputVar%,1
 *
 *  Behavior:
 *    - Trigger: input variable change
 *    - Input format: comma-separated values, e.g. "0,1,1,0,1" or "7,3,5,0,2,1,3"
 *    - Trimming: if length > maxLength, drop oldest (leftmost) entries
 *    - Non-numeric tokens: log a warning and skip them
 *    - Empty/missing input: average is 0
 *    - Output: rounded to `precision` decimal places
 *    - Logging: warnings and errors only
 */
 
definition(
    name: "Running Average",
    namespace: "@jess",
    author: "Jessica Jones",
    description: "Maintains a running average from a comma-separated list stored in a Hub (string) Variable, and outputs it to a Hub Decimal Variable.",
    category: "Tools & Utilities",
    iconUrl: "",
    iconX2Url: ""
)
 
preferences {
    page(name: "mainPage")
}
 
def mainPage() {
    dynamicPage(name: "mainPage", title: "Running Average", install: true, uninstall: true) {
        section("Variables") {
            input(
                name: "inputVarName",
                type: "string",
                title: "Input Hub Variable name (comma-separated string)",
                required: true
            )
            if (inputVarName) {
                String rawValue = getGlobalVar(inputVarName)?.value?.toString() ?: "(not found)"
                String displayValue = formatValueForDisplay(rawValue)
                int valueCount = rawValue == "(not found)" ? 0 : rawValue.split(",", -1).size()
                String note = valueCount > 10 ? " (split into groups of 10 for legibility):<br>" : ": "
                paragraph("Current value${note}<code>${displayValue}</code>")
            }
            
            input(
                name: "outputVarName",
                type: "string",
                title: "Output Hub Variable name (decimal/number)",
                required: true
            )
            if (outputVarName) {
                String outputValue = getGlobalVar(outputVarName)?.value?.toString() ?: "(not found)"
                paragraph("Current value: <code>${outputValue}</code>")
            }
        }
        section("Settings") {
            input(
                name: "maxLength",
                type: "number",
                title: "Maximum list length",
                required: true,
                defaultValue: 10,
                range: "1..*"
            )
            input(
                name: "precision",
                type: "number",
                title: "Output precision (decimal places)",
                required: true,
                defaultValue: 3,
                range: "0..10"
            )
        }
        section("Name") {
            label(title: "Assign a name", required: false)
        }
    }
}

def installed() {
    initialize()
}
 
def updated() {
    unsubscribe()
    initialize()
}
 
def uninstalled() {
    // Nothing persistent to clean up.
}
 
def initialize() {
    if (!inputVarName || !outputVarName) {
        log.warn "Running Average: input or output variable name is not set; not subscribing."
        return
    }
 
    // Subscribe to changes on the named Hub Variable.
    // Hub Variables emit events of the form "variable:<name>".
    def eventName = "variable:${inputVarName}"
    subscribe(location, eventName, inputVarChanged)
 
    // Run once on (re)install/update so the output reflects the current input.
    processInput()
}
 
def inputVarChanged(evt) {
    processInput()
}

private String formatValueForDisplay(String raw) {
    // Split the comma-separated values and insert <br> every 10 values.
    if (raw == "(not found)") {
        return raw
    }
    
    List<String> values = raw.split(",", -1)
    List<String> groups = []
    
    for (int i = 0; i < values.size(); i += 10) {
        int end = Math.min(i + 10, values.size())
        groups << values[i..<end].join(",")
    }
    
    return groups.join("<br>")
}
 
private void processInput() {
    String raw = getGlobalVar(inputVarName)?.value?.toString()
 
    // If the variable doesn't exist or is empty, the average is 0.
    if (raw == null || raw.trim().isEmpty()) {
        writeOutput(0.0)
        return
    }
 
    // Split on commas and trim whitespace from each token.
    List<String> tokens = raw.split(",", -1).collect { it.trim() }
 
    // Trim from the left if we exceed the maximum length.
    int max = (maxLength as Integer)
    boolean trimmed = false
    if (tokens.size() > max) {
        tokens = tokens.subList(tokens.size() - max, tokens.size())
        trimmed = true
    }
 
    // If we trimmed, write the trimmed list back to the input variable so
    // the stored history reflects the cap.
    if (trimmed) {
        String newRaw = tokens.join(",")
        def setOk = setGlobalVar(inputVarName, newRaw)
        if (!setOk) {
            log.warn "Running Average: failed to write trimmed value back to '${inputVarName}'."
        }
    }
 
    // Parse numeric values; warn and skip non-numeric tokens.
    List<BigDecimal> nums = []
    tokens.each { String tok ->
        if (tok == null || tok.isEmpty()) {
            log.warn "Running Average: empty token in '${inputVarName}'; skipping."
            return
        }
        try {
            nums << new BigDecimal(tok)
        } catch (NumberFormatException e) {
            log.warn "Running Average: non-numeric value '${tok}' in '${inputVarName}'; skipping."
        }
    }
 
    BigDecimal avg
    if (nums.isEmpty()) {
        avg = 0.0
    } else {
        BigDecimal sum = nums.inject(0.0 as BigDecimal) { acc, v -> acc + v }
        int p = (precision as Integer)
        avg = sum.divide(new BigDecimal(nums.size()), p, java.math.RoundingMode.HALF_UP)
    }
 
    writeOutput(avg)
}
 
private void writeOutput(BigDecimal value) {
    int p = (precision as Integer)
    BigDecimal rounded = value.setScale(p, java.math.RoundingMode.HALF_UP)
 
    def ok = setGlobalVar(outputVarName, rounded)
    if (!ok) {
        log.warn "Running Average: failed to write to output variable '${outputVarName}'. " +
                 "Make sure it exists and is a number/decimal type."
    }
}
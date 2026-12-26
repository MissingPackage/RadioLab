// Ties a script to an experiment guided by the phone. Load it with an empty scope:
//
//     let lab = load(__dirname + "/radiolab.js", {});
//     let config = lab.begin({ duration: 30, interval: 1 }, ["time_s", "value"]);
//     while (lab.running()) {
//         lab.record([lab.time, 42]);
//         lab.wait(config.interval);
//     }
//     lab.end();
//
// Three files are kept in the folder of the run: config.js, written by the phone, next to the
// script; status.json and results.csv, written here. Started without a phone, the script uses its
// own defaults and writes to /ext/apps_data/radiolab/by_hand.
//
// A module can be loaded only once: use lab.storage instead of require("storage").
({
    storage: require("storage"),
    schema: 1,
    id: "by_hand",
    folder: "/ext/apps_data/radiolab/by_hand",
    config: undefined,

    // Seconds since begin(). The Flipper gives scripts no clock: this is the sum of the waits, a
    // little less than the true time.
    time: 0,
    rows: 0,
    state: "RUNNING",
    message: "",
    pending: "",
    told: 0,
    looked: 0,
    stopping: false,

    // Reads the parameters chosen on the phone over these defaults, and opens the results.
    begin: function (defaults, columns) {
        this.config = defaults;
        let given = __dirname + "/config.js";
        if (this.storage.fileExists(given)) {
            let run = load(given, {});
            this.id = run.id;
            this.folder = run.folder;
            for (let name in run.config) this.config[name] = run.config[name];
        }
        this.makeFolders(this.folder);
        for (let i = 0; !this.write("results.csv", "create_always", this.line(columns)); i++) {
            if (i === 40) die("Cannot write " + this.folder);
            delay(100);
        }
        this.tell();
        print("RadioLab", this.id);
        return this.config;
    },

    // False when the duration has passed or the phone asked to stop.
    running: function () {
        if (this.config.duration !== undefined && this.time >= this.config.duration) return false;
        this.look();
        return !this.stopping;
    },

    // Waits, and meanwhile tells the phone that the script is alive.
    wait: function (seconds) {
        let left = seconds;
        while (left > 0 && !this.stopping) {
            let part = left > 0.5 ? 0.5 : left;
            delay(part * 1000);
            left = left - part;
            this.time = this.time + part;
            if (this.time - this.told >= 2) this.tell();
            this.look();
        }
    },

    // Adds a row to the results. undefined is a missing value.
    record: function (values) {
        this.pending += this.line(values);
        this.rows++;
        if (this.pending.length > 400) this.flush();
    },

    // Ends the experiment. Call it at the end of the script.
    end: function () {
        this.state = this.stopping ? "CANCELLED" : "COMPLETED";
        this.close();
        print(this.state, this.rows, "rows");
    },

    // Ends the experiment and the script because something is wrong.
    fail: function (message) {
        this.state = "FAILED";
        this.message = message;
        this.close();
        die(message);
    },

    // What follows is for the functions above.

    close: function () {
        for (let i = 0; i < 40 && !this.flush(); i++) delay(100);
        for (let i = 0; i < 40 && !this.tell(); i++) delay(100);
    },

    look: function () {
        if (this.time - this.looked < 0.5) return;
        this.looked = this.time;
        if (this.storage.fileExists(this.folder + "/stop")) this.stopping = true;
    },

    // While the phone reads a file the Flipper refuses to open it: what cannot be written now is kept.
    write: function (name, mode, text) {
        let file = this.storage.openFile(this.folder + "/" + name, "w", mode);
        if (file === undefined) return false;
        file.write(text);
        file.close();
        return true;
    },

    flush: function () {
        if (this.pending === "") return true;
        if (this.write("results.csv", "open_append", this.pending)) {
            this.pending = "";
            return true;
        }
        if (this.pending.length > 4000) die("Cannot write " + this.folder);
        return false;
    },

    tell: function () {
        this.flush();
        let text = "{\"schema\":" + this.schema.toString() + ",\"id\":" + this.quote(this.id) + ",\"state\":" + this.quote(this.state)
            + ",\"seconds\":" + this.time.toString() + ",\"rows\":" + this.rows.toString() + ",\"message\":" + this.quote(this.message) + "}\n";
        this.told = this.time;
        return this.write("status.json", "create_always", text);
    },

    makeFolders: function (path) {
        for (let i = 5; i <= path.length; i++) {
            if (i < path.length && path[i] !== "/") continue;
            let part = path.slice(0, i);
            if (!this.storage.directoryExists(part)) this.storage.makeDirectory(part);
        }
    },

    line: function (values) {
        let text = "";
        for (let i = 0; i < values.length; i++) {
            if (i > 0) text += ",";
            text += this.cell(values[i]);
        }
        return text + "\n";
    },

    cell: function (value) {
        if (value === undefined || value === null || isNaN(value)) return "";
        if (typeof value === "number") return value.toString();
        if (typeof value === "boolean") return value ? "1" : "0";
        let text = "\"";
        for (let i = 0; i < value.length; i++) text += value[i] === "\"" ? "\"\"" : value[i];
        return text + "\"";
    },

    quote: function (value) {
        let text = "\"";
        for (let i = 0; i < value.length; i++) {
            let c = value[i];
            if (c === "\"" || c === "\\") text += "\\";
            text += c === "\n" ? " " : c;
        }
        return text + "\"";
    },
});

class CourseModel {
  final String id;
  final String code;
  final String name;
  final String department;
  final int credits;
  final String semester;
  final int studentsEnrolled;
  final double progress;
  final String status;
  final String instructor;
  final String? instructorId;
  final List<Map<String, dynamic>> syllabus;

  CourseModel({
    required this.id,
    required this.code,
    required this.name,
    required this.department,
    required this.credits,
    required this.semester,
    required this.studentsEnrolled,
    required this.progress,
    this.status = 'Active',
    this.instructor = 'Unassigned',
    this.instructorId,
    this.syllabus = const [],
  });

  factory CourseModel.fromJson(Map<String, dynamic> json) {
    final rawSyllabus = json['syllabus'];
    final parsedSyllabus = rawSyllabus is List
        ? rawSyllabus
            .whereType<Map>()
            .map((e) => Map<String, dynamic>.from(e))
            .toList()
        : <Map<String, dynamic>>[];

    return CourseModel(
      id: json['id']?.toString() ?? '',
      code: (json['courseCode'] ?? json['code'])?.toString() ?? '',
      name: (json['courseName'] ?? json['name'])?.toString() ?? '',
      department: json['department']?.toString() ?? '',
      credits: (json['credits'] as num?)?.toInt() ?? 0,
      semester: json['semester']?.toString() ?? '',
      studentsEnrolled:
          (json['studentsEnrolled'] ?? json['enrollmentCount'] as num?)
                  ?.toInt() ??
              0,
      progress: (json['progress'] as num?)?.toDouble() ?? 0.0,
      status: json['status']?.toString() ?? 'Active',
      instructor:
          (json['instructorName'] ?? json['instructor'])?.toString() ??
              'Unassigned',
      instructorId: json['instructorId']?.toString(),
      syllabus: parsedSyllabus,
    );
  }

  Map<String, dynamic> toJson() {
    return {
      'id': id,
      'code': code,
      'courseCode': code,
      'name': name,
      'courseName': name,
      'department': department,
      'credits': credits,
      'semester': semester,
      'studentsEnrolled': studentsEnrolled,
      'progress': progress,
      'status': status,
      'instructor': instructor,
      'instructorId': instructorId,
      'syllabus': syllabus,
    };
  }
}

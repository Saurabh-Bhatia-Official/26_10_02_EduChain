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
  final String description;

  CourseModel({
    required this.id,
    required this.code,
    required this.name,
    required this.department,
    required this.credits,
    required this.semester,
    required this.studentsEnrolled,
    required this.progress,
    this.status = '',
    this.instructor = '',
    this.description = '',
  });

  factory CourseModel.fromJson(Map<String, dynamic> json) {
    return CourseModel(
      id: json['id']?.toString() ?? '',
        code: json['courseCode']?.toString() ?? json['code']?.toString() ?? '',
        name: json['courseName']?.toString() ?? json['name']?.toString() ?? '',
        department: json['department']?.toString() ?? '',
        credits: (json['credits'] as num?)?.toInt() ?? 0,
        semester: json['semester']?.toString() ?? '',
        studentsEnrolled: (json['enrollmentCount'] as num?)?.toInt() ??
          (json['studentsEnrolled'] as num?)?.toInt() ?? 0,
        progress: (json['progress'] as num?)?.toDouble() ?? 0,
      status: json['status']?.toString() ?? 'Active',
      instructor: json['instructorName']?.toString() ?? json['instructor']?.toString() ?? '',
      description: json['description']?.toString() ?? '',
    );
  }

  Map<String, dynamic> toJson() {
    return {
      'id': id,
      'code': code,
      'name': name,
      'department': department,
      'credits': credits,
      'semester': semester,
      'studentsEnrolled': studentsEnrolled,
      'progress': progress,
      'status': status,
      'instructor': instructor,
      'description': description,
    };
  }
}

